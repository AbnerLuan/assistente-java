package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.email.Email;

/**
 * Spec AS, CAAS.7 a CAAS.12: o anual em 12x no cartão como periodicidade própria ({@code anual_parcelado}): um parcelamento no Asaas (nunca assinatura), as 12 parcelas no histórico mas só
 * o início do período como vencimento, o aviso de renovação 35 dias antes (uma vez por período), a troca de periodicidade em teste não ligada e o cancelamento no fim do período que cancela
 * no Asaas na hora. Tudo pelo {@code AsaasFalso}; os valores (12 x 237,00) são de teste.
 */
class AnualParceladoTest extends BaseDaCobranca {

	@Autowired
	private ConciliacaoDoAsaas conciliacao;

	@BeforeEach
	void planoComParcelamento() {
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 23700 WHERE codigo = 'estetica-essencial'").update());
	}

	private long assinarParcelado(long cliente, String testeAte) {
		var r = naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual_parcelado", "teste_ate", testeAte));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("assinatura_id").asLong();
	}

	private String ligar(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas";
	}

	private tools.jackson.databind.JsonNode assinaturaDaFicha(long cliente) {
		return corpo(naEquipe("GET", "/api/equipe/clientes/" + cliente + "/cobranca", null)).get("assinatura");
	}

	private List<String> assuntosParaEquipe() {
		return carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test")).map(Email::assunto).toList();
	}

	@Test
	void caas7_ligar_o_anual_parcelado_cria_o_parcelamento_no_cartao_e_devolve_o_link_da_primeira_parcela() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(ASAAS.pedidos("POST", "/subscriptions")).as("nunca assinatura do Asaas").isEmpty();
		var pedidos = ASAAS.pedidos("POST", "/payments");
		assertThat(pedidos).hasSize(1);
		var corpo = pedidos.getFirst().json();
		assertThat(corpo.get("installmentCount").asInt()).isEqualTo(12);
		assertThat(corpo.get("totalValue").decimalValue()).isEqualByComparingTo("2844");
		assertThat(corpo.get("billingType").asString()).isEqualTo("CREDIT_CARD");
		assertThat(corpo.get("dueDate").asString()).isEqualTo("2026-12-05");
		assertThat(corpo.get("customer").asString()).isEqualTo(ASAAS.idDoCliente());
		assertThat(corpo.get("externalReference").asString()).isEqualTo("dr-parcelamento-" + id);
		String parcelamento = (String) ASAAS.cobrancaDe(ASAAS.idsDeCobrancas().getFirst()).get("installment");
		assertThat(escalarNaCamada(String.class, "SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", id)).isEqualTo(parcelamento);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).as("as 12 no histórico").isEqualTo(12L);
		var primeira = ASAAS.cobrancasDoParcelamento(parcelamento).getFirst();
		assertThat(corpo(r).get("link_fatura").asString()).isEqualTo(primeira.get("invoiceUrl"));
		assertThat(corpo(r).get("asaas_parcelamento_id").asString()).isEqualTo(parcelamento);
		assertThat(estadoDaAssinatura(id)).as("segue no teste: as parcelas 2 a 12 não são vencimentos").isEqualTo("teste");
		var a = assinaturaDaFicha(c.clienteId());
		assertThat(a.get("proximo_vencimento").asString()).isEqualTo("2026-12-05");
		assertThat(a.get("ligada_no_asaas").asBoolean()).isTrue();
		assertThat(a.get("valor_proximo_vencimento_centavos").asLong()).as("o total do parcelamento").isEqualTo(284_400L);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("ainda dentro do período").isEqualTo(409);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas/cartao", null))).isEqualTo(409);
	}

	@Test
	void caas7_o_parcelado_so_vai_no_cartao_e_a_repeticao_depois_de_prazo_estourado_nao_duplica() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinarParcelado(c.clienteId(), "2026-12-05");
		var boleto = naEquipe("POST", ligar(c.clienteId()), json("forma", "boleto"));
		assertThat(status(boleto)).isEqualTo(422);
		assertThat(detalhe(boleto)).isEqualTo("parcelado_so_no_cartao");
		ASAAS.demorarDepoisDeProcessar("POST /payments", 3_500);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(502);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		assertThat(ASAAS.idsDeCobrancas()).as("um parcelamento só").hasSize(12);
	}

	@Test
	void caas8_plano_sem_parcelamento_recusa_criar_trocar_e_ligar() {
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = NULL, anual_parcela_centavos = NULL WHERE codigo = 'estetica-essencial'").update());
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		var criar = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual_parcelado", "teste_ate", "2026-12-05"));
		assertThat(status(criar)).isEqualTo(422);
		assertThat(detalhe(criar)).isEqualTo("plano_sem_parcelado");
		assinar(c.clienteId(), "2026-12-05");
		var trocar = naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "anual_parcelado"));
		assertThat(status(trocar)).isEqualTo(422);
		assertThat(detalhe(trocar)).isEqualTo("plano_sem_parcelado");
		naCamada(j -> j.sql("UPDATE equipe.assinatura SET periodicidade = 'anual_parcelado' WHERE cliente_id = ?").params(c.clienteId()).update());
		var ligar = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(ligar)).isEqualTo(422);
		assertThat(detalhe(ligar)).isEqualTo("plano_sem_parcelado");
		assertThat(ASAAS.pedidos("POST", "/payments")).isEmpty();
	}

	@Test
	void caas9_pago_o_parcelamento_as_12_entram_ligadas_o_estado_e_ativa_e_o_proximo_vencimento_e_em_12_meses() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		String parcelamento = escalarNaCamada(String.class, "SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", id);
		ASAAS.pagarParcelamento(parcelamento, "2026-12-05");
		hoje(2026, 12, 6);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ? AND estado = 'pago'", id)).isEqualTo(12L);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("ativa");
		assertThat(escalarNaCamada(Boolean.class, "SELECT cartao_confirmado_em IS NOT NULL FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		assertThat(assinaturaDaFicha(c.clienteId()).get("proximo_vencimento").asString()).isEqualTo("2027-12-05");
		// nenhuma parcela 2 a 12 gera atraso: a régua em cada mês segue ativa
		for (int mes = 1; mes <= 11; mes++) {
			hoje(2027, mes, 20);
			voltaDaRegua();
			assertThat(estadoDaAssinatura(id)).as("2027-" + mes).isEqualTo("ativa");
		}
		// o fim do período sem renovação conta como vencimento (mesma regra do teste)
		hoje(2027, 12, 6);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("atrasada");
		hoje(2027, 12, 10);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("suspensa");
	}

	@Test
	void caas9_parcela_um_em_aberto_e_vencida_atrasa_e_as_outras_onze_nao_contam() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		hoje(2026, 12, 8);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).as("3 dias de atraso da 1ª, só dela").isEqualTo("atrasada");
		assertThat(assinaturaDaFicha(c.clienteId()).get("dias_de_atraso").asInt()).isEqualTo(3);
	}

	@Test
	void caas10_a_equipe_e_avisada_35_dias_antes_do_fim_do_periodo_uma_vez_e_a_renovacao_cria_o_parcelamento_seguinte() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		String primeiro = escalarNaCamada(String.class, "SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", id);
		ASAAS.pagarParcelamento(primeiro, "2026-12-05");
		hoje(2026, 12, 6);
		ForaDoContexto.chamar(() -> conciliacao.conciliar());
		carteiro.zerar();
		hoje(2027, 10, 30);
		voltaDaRegua();
		assertThat(assuntosParaEquipe()).as("faltam 36 dias: ainda não").noneMatch(a -> a.contains("renovar"));
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("antes da janela").isEqualTo(409);
		hoje(2027, 10, 31);
		voltaDaRegua();
		assertThat(assuntosParaEquipe()).as("35 dias antes de 05/12/2027").anyMatch(a -> a.contains("renovar"));
		carteiro.zerar();
		hoje(2027, 11, 5);
		voltaDaRegua();
		assertThat(assuntosParaEquipe()).as("uma vez por período").noneMatch(a -> a.contains("renovar"));

		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var pedidos = ASAAS.pedidos("POST", "/payments");
		assertThat(pedidos).hasSize(2);
		assertThat(pedidos.getLast().json().get("dueDate").asString()).as("o novo período começa no fim do anterior").isEqualTo("2027-12-05");
		assertThat(pedidos.getLast().json().get("externalReference").asString()).isEqualTo("dr-parcelamento-" + id + "-2027-12-05");
		assertThat(escalarNaCamada(String.class, "SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", id)).isNotEqualTo(primeiro);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(24L);
		assertThat(assinaturaDaFicha(c.clienteId()).get("proximo_vencimento").asString()).isEqualTo("2027-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).as("o período novo já está ligado").isEqualTo(409);
	}

	@Test
	void caas11_trocar_a_periodicidade_so_em_teste_nao_ligada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		var r = naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "anual_parcelado"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT periodicidade FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("anual_parcelado");
		assertThat(escalarNaCamada(Long.class,
				"SELECT p.valor_centavos FROM equipe.assinatura a JOIN equipe.preco_do_plano p ON p.id = a.preco_id WHERE a.id = ?", id))
				.as("a versão de preço anual").isEqualTo(ANUAL);
		assertThat(status(naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "mensal")))).isEqualTo(200);
		assertThat(escalarNaCamada(Long.class,
				"SELECT p.valor_centavos FROM equipe.assinatura a JOIN equipe.preco_do_plano p ON p.id = a.preco_id WHERE a.id = ?", id))
				.isEqualTo(MENSAL);
		var invalida = naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "semanal"));
		assertThat(status(invalida)).isEqualTo(422);

		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		var ligada = naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "anual"));
		assertThat(status(ligada)).isEqualTo(409);
		assertThat(detalhe(ligada)).isEqualTo("ja_ligada");

		var fora = clienteComConta("Clínica B", "b@exemplo.com.br");
		long idFora = assinar(fora.clienteId(), "2026-11-20");
		naCamada(j -> j.sql("UPDATE equipe.assinatura SET estado = 'ativa' WHERE id = ?").params(idFora).update());
		var rFora = naEquipe("PATCH", "/api/equipe/clientes/" + fora.clienteId() + "/assinatura", json("periodicidade", "anual"));
		assertThat(status(rFora)).isEqualTo(409);
		assertThat(detalhe(rFora)).isEqualTo("fora_do_teste");
		assertThat(status(naEquipe("PATCH", "/api/equipe/clientes/99999/assinatura", json("periodicidade", "anual")))).isEqualTo(404);
	}

	@Test
	void caas12_cancelar_no_fim_do_periodo_cancela_no_asaas_na_hora_e_se_falhar_a_regua_repete() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("DELETE /subscriptions", 1);
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar",
				json("motivo", "pediu para sair", "quando", "fim_do_periodo"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).as("na hora do agendamento").hasSize(1);
		assertThat(estadoDaAssinatura(id)).as("a assinatura daqui segue viva até a data").isEqualTo("teste");
		assertThat(escalarNaCamada(String.class, "SELECT cancelar_em::text FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("2026-12-05");
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).as("o Asaas falhou")
				.isTrue();
		voltaDaRegua();
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).as("a régua repetiu").hasSize(2);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		voltaDaRegua();
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).as("feito, não repete").hasSize(2);
	}

	@Test
	void caas12_se_o_asaas_funciona_cancela_de_primeira() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar",
				json("motivo", "pediu para sair", "quando", "fim_do_periodo")))).isEqualTo(200);
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).hasSize(1);
		assertThat(ASAAS.quantasAssinaturas()).isZero();
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
	}

	@Test
	void caas12_depois_do_cancelamento_no_asaas_a_conciliacao_e_a_conferencia_de_valor_nao_chamam_a_assinatura_removida() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar",
				json("motivo", "pediu para sair", "quando", "fim_do_periodo")))).isEqualTo(200);
		int leituras = ASAAS.pedidos("GET", "/payments").size() + ASAAS.pedidos("GET", "/subscriptions").size() + ASAAS.pedidos("POST", "/payments").size()
				+ ASAAS.pedidos("POST", "/subscriptions").size();
		voltaDaRegua();
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		int depois = ASAAS.pedidos("GET", "/payments").size() + ASAAS.pedidos("GET", "/subscriptions").size() + ASAAS.pedidos("POST", "/payments").size()
				+ ASAAS.pedidos("POST", "/subscriptions").size();
		assertThat(depois).as("nenhuma chamada nova ao Asaas sobre a assinatura removida").isEqualTo(leituras);
	}
}
