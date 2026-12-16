package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.AsaasFalso;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, A2, CAA.12 a CAA.15 e CAA.17: ligar a cobrança no Asaas falso (cliente, assinatura e a primeira cobrança), a repetição depois de um prazo estourado (o {@code externalReference}
 * evita duplicar), as falhas (401, 400 com erros, 500, demora) sem a chave nem o corpo no log, o cancelamento que se repete e a sincronização de cobranças.
 */
@ExtendWith(OutputCaptureExtension.class)
class LigacaoNoAsaasTest extends BaseDaCobranca {

	private String ligar(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas";
	}

	@Test
	void caa12_liga_cliente_assinatura_e_primeira_cobranca_com_chave_e_user_agent() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var cliente = ASAAS.pedidos("POST", "/customers");
		assertThat(cliente).hasSize(1);
		var corpoDoCliente = cliente.getFirst().json();
		assertThat(corpoDoCliente.get("name").asString()).isEqualTo("Clínica A Ltda");
		assertThat(corpoDoCliente.get("cpfCnpj").asString()).as("só os dígitos").isEqualTo("11222333000181");
		assertThat(corpoDoCliente.get("email").asString()).isEqualTo("a@exemplo.com.br");
		assertThat(corpoDoCliente.get("externalReference").asString()).isEqualTo("dr-cliente-" + c.clienteId());
		assertThat(corpoDoCliente.get("notificationDisabled").asBoolean()).isFalse();
		var assinatura = ASAAS.pedidos("POST", "/subscriptions");
		assertThat(assinatura).hasSize(1);
		assertThat(assinatura.getFirst().corpo()).as("o valor com duas casas").contains("\"value\":297.00");
		var corpo = assinatura.getFirst().json();
		assertThat(corpo.get("billingType").asString()).isEqualTo("CREDIT_CARD");
		assertThat(corpo.get("cycle").asString()).isEqualTo("MONTHLY");
		assertThat(corpo.get("nextDueDate").asString()).isEqualTo("2026-12-05");
		assertThat(corpo.get("externalReference").asString()).isEqualTo("dr-assinatura-" + id);
		assertThat(corpo.get("customer").asString()).isEqualTo(ASAAS.idDoCliente());
		assertThat(ASAAS.pedidos()).allSatisfy(p -> {
			assertThat(p.cabecalhos()).containsEntry("access_token", AsaasFalso.CHAVE).containsEntry("user-agent", AsaasFalso.USER_AGENT);
			assertThat(p.caminho() + p.consulta()).as("a chave nunca na URL").doesNotContain(AsaasFalso.CHAVE).doesNotContain("aact");
		});
		assertThat(ASAAS.pedidos("GET", "/payments")).as("a primeira cobrança").isNotEmpty();
		assertThat(escalarNaCamada(String.class, "SELECT asaas_cliente_id FROM equipe.conta WHERE cliente_id = ?", c.clienteId()))
				.isEqualTo(ASAAS.idDoCliente());
		assertThat(escalarNaCamada(String.class, "SELECT asaas_assinatura_id FROM equipe.assinatura WHERE id = ?", id))
				.isEqualTo(ASAAS.idsDeAssinaturas().getFirst());
		var pagamento = linhasNaCamada("SELECT estado, valor_centavos, link_fatura, forma FROM equipe.pagamento WHERE assinatura_id = ?", id);
		assertThat(pagamento).hasSize(1);
		assertThat(pagamento.getFirst()).containsEntry("estado", "pendente").containsEntry("valor_centavos", MENSAL).containsEntry("forma", "cartao");
		assertThat((String) pagamento.getFirst().get("link_fatura")).startsWith("https://sandbox.asaas.test/i/");
		assertThat(corpo(r).get("asaas_assinatura_id").asString()).isEqualTo(ASAAS.idsDeAssinaturas().getFirst());
		assertThat(corpo(r).get("link_fatura").asString()).isEqualTo(pagamento.getFirst().get("link_fatura"));
	}

	@Test
	void caa12_boleto_no_anual_vira_yearly_e_condicao_vigente_muda_o_valor_do_primeiro_vencimento() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		var criada = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual", "teste_ate", "2026-12-05"));
		assertThat(status(criada)).isEqualTo(201);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/condicoes",
				json("tipo", "desconto_valor", "valor", 3_300, "motivo", "acordo")))).isEqualTo(201);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "boleto")))).isEqualTo(200);
		var corpo = ASAAS.pedidos("POST", "/subscriptions").getFirst().json();
		assertThat(corpo.get("billingType").asString()).isEqualTo("BOLETO");
		assertThat(corpo.get("cycle").asString()).isEqualTo("YEARLY");
		assertThat(corpo.get("value").decimalValue()).isEqualByComparingTo("2640.00");
	}

	@Test
	void caa13_prazo_estourado_depois_de_criar_o_cliente_a_repeticao_acha_o_que_existe_e_a_terceira_da_409() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		ASAAS.demorarDepoisDeProcessar("POST /customers", 3_500);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("a primeira estoura o prazo").isEqualTo(502);
		assertThat(ASAAS.quantosClientes()).isEqualTo(1);
		var segunda = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(segunda)).as(texto(segunda)).isEqualTo(200);
		assertThat(ASAAS.quantosClientes()).isEqualTo(1);
		assertThat(ASAAS.quantasAssinaturas()).isEqualTo(1);
		assertThat(ASAAS.pedidos("POST", "/customers")).as("não criou outro").hasSize(1);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("a terceira").isEqualTo(409);
	}

	@Test
	void caa13_prazo_estourado_depois_de_criar_a_assinatura_a_repeticao_nao_cria_outra() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		ASAAS.demorarDepoisDeProcessar("POST /subscriptions", 3_500);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(502);
		assertThat(ASAAS.quantasAssinaturas()).isEqualTo(1);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		assertThat(ASAAS.quantasAssinaturas()).isEqualTo(1);
		assertThat(ASAAS.pedidos("POST", "/subscriptions")).hasSize(1);
	}

	@Test
	void caa14_falhas_do_asaas_dao_502_sem_a_chave_nem_o_corpo_no_log_e_o_que_ja_foi_ligado_fica(CapturedOutput saida) {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		ASAAS.responderSempreCom(401, "{\"errors\":[{\"code\":\"invalid_access_token\",\"description\":\"CORPO-DO-ASAAS-NAO-VAI-AO-LOG\"}]}");
		var r401 = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r401)).isEqualTo(502);
		assertThat(detalhe(r401)).isEqualTo("asaas_indisponivel");
		ASAAS.responderSempreCom(400, "{\"errors\":[{\"code\":\"invalid_customer\",\"description\":\"descricao-da-recusa-vai-ao-log\"}]}");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(502);
		ASAAS.responderSempreCom(500, "{}");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(502);
		ASAAS.responderSempreCom(0, "");
		ASAAS.demorarTudo(3_500);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(502);
		ASAAS.demorarTudo(0);
		assertThat(saida.getAll()).contains("invalid_customer").contains("Asaas recusou a chave").doesNotContain("CORPO-DO-ASAAS-NAO-VAI-AO-LOG")
				.as("a descrição do 400 vai ao log (DAS3.5); a do 401 não").contains("descricao-da-recusa-vai-ao-log")
				.doesNotContain(AsaasFalso.CHAVE);

		// o cliente nasce e a assinatura falha: o que já existe continua ligado
		ASAAS.falharAsProximas("POST /subscriptions", 1);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(502);
		assertThat(escalarNaCamada(String.class, "SELECT asaas_cliente_id FROM equipe.conta WHERE cliente_id = ?", c.clienteId()))
				.isEqualTo(ASAAS.idDoCliente());
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("repetir continua de onde parou").isEqualTo(200);
		assertThat(ASAAS.quantosClientes()).isEqualTo(1);
	}

	@Test
	void caa14_conta_sem_documento_ou_sem_e_mail_da_422_sem_nenhum_pedido_ao_asaas() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.conta SET documento = '  ' WHERE cliente_id = ?").params(c.clienteId()).update());
		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("dados_de_cobranca");
		assertThat(ASAAS.pedidos()).isEmpty();
		var semConta = criarCliente("Sem conta", "sem@exemplo.com.br");
		assinar(semConta.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(semConta.clienteId()), json("forma", "cartao")))).isEqualTo(422);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "pix")))).as("forma fora da lista").isEqualTo(422);
		assertThat(status(naEquipe("POST", ligar(99), json("forma", "cartao")))).isEqualTo(404);
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caa15_cancelar_manda_o_delete_e_se_falhar_a_regua_repete_ate_dar_certo() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("DELETE /subscriptions", 1);
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "agora"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(estadoDaAssinatura(id)).isEqualTo("cancelada");
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).hasSize(1);
		voltaDaRegua();
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).as("a régua repetiu").hasSize(2);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(ASAAS.quantasAssinaturas()).isZero();
		voltaDaRegua();
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).as("feito, não repete").hasSize(2);
	}

	@Test
	void caa17_sincronizar_aplica_o_mapa_de_status_e_a_avulsa_entra_na_assinatura_vigente() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		String cliente = ASAAS.idDoCliente();
		String assinatura = ASAAS.idsDeAssinaturas().getFirst();
		String paga = ASAAS.cobranca(cliente, assinatura, "RECEIVED", "2026-10-20", "297.00", "CREDIT_CARD");
		ASAAS.paga(paga, "2026-10-20");
		ASAAS.cobranca(cliente, assinatura, "OVERDUE", "2026-09-20", "297.00", "CREDIT_CARD");
		ASAAS.cobranca(cliente, assinatura, "REFUNDED", "2026-08-20", "297.10", "CREDIT_CARD");
		ASAAS.cobranca(cliente, null, "PENDING", "2026-12-10", "97.00", "PIX");
		var r = naEquipe("POST", ligar(c.clienteId()) + "/sincronizar", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var linhas = linhasNaCamada(
				"SELECT vencimento::text AS v, estado, valor_centavos, asaas_assinatura_id, forma FROM equipe.pagamento WHERE assinatura_id = ? ORDER BY vencimento",
				id);
		assertThat(linhas).extracting(l -> l.get("v") + ":" + l.get("estado")).contains("2026-08-20:estornado", "2026-09-20:atrasado", "2026-10-20:pago",
				"2026-12-10:pendente");
		var estornada = linhas.stream().filter(l -> l.get("v").equals("2026-08-20")).findFirst().orElseThrow();
		assertThat(estornada.get("valor_centavos")).isEqualTo(29_710L);
		var avulsa = linhas.stream().filter(l -> l.get("v").equals("2026-12-10")).findFirst().orElseThrow();
		assertThat(avulsa.get("asaas_assinatura_id")).as("a avulsa não é da assinatura do Asaas").isNull();
		assertThat(avulsa.get("forma")).isEqualTo("pix");
		assertThat(corpo(r).get("pagamentos").asInt()).isGreaterThanOrEqualTo(4);
		assertThat(estadoDaAssinatura(id)).as("o estado é recalculado: a vencida há mais de 15 dias cancela").isEqualTo("cancelada");
		assertThat(status(naEquipe("POST", ligar(99) + "/sincronizar", null))).isEqualTo(404);
	}

	@Test
	void sincronizar_com_o_asaas_fora_do_ar_da_502() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		ASAAS.responderSempreCom(500, "{}");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()) + "/sincronizar", null))).isEqualTo(502);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("já ligada").isEqualTo(409);
	}

	@Test
	void caa13_dois_pedidos_ao_mesmo_tempo_criam_um_cliente_e_uma_assinatura_so_e_o_segundo_recebe_409() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		ASAAS.demorarDepoisDeProcessar("POST /customers", 800);
		var largada = new java.util.concurrent.CountDownLatch(1);
		var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			var a = executor.submit(() -> {
				largada.await();
				return status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")));
			});
			var b = executor.submit(() -> {
				largada.await();
				return status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")));
			});
			largada.countDown();
			assertThat(java.util.List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 409);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(ASAAS.pedidos("POST", "/customers")).as("nunca um segundo POST").hasSize(1);
		assertThat(ASAAS.pedidos("POST", "/subscriptions")).hasSize(1);
		assertThat(ASAAS.quantosClientes()).isEqualTo(1);
		assertThat(ASAAS.quantasAssinaturas()).isEqualTo(1);
		assertThat(escalarNaCamada(Boolean.class, "SELECT ligando_desde IS NULL FROM equipe.assinatura WHERE cliente_id = ?", c.clienteId()))
				.as("a marca foi solta").isTrue();
	}

	@Test
	void caa13_a_marca_de_ligacao_em_curso_recusa_com_409_sem_nenhum_pedido_e_vence_sozinha() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.assinatura SET ligando_desde = ? WHERE cliente_id = ?")
				.params(relogio.instant().atOffset(java.time.ZoneOffset.UTC), c.clienteId()).update());
		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("ligacao_em_curso");
		assertThat(ASAAS.pedidos()).isEmpty();
		relogio.avancar(java.time.Duration.ofMinutes(3));
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("a marca de um processo que caiu vence").isEqualTo(200);
	}
}
