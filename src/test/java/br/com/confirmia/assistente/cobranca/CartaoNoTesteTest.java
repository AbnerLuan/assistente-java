package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ConciliacaoDoAsaas;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec AS, CAAS.1 a CAAS.6: o cartão no teste pelo checkout recorrente do Asaas. O link nasce com o cliente do Asaas (nunca {@code customerData}), o 1º vencimento e o valor da ligação
 * comum; o mesmo link vale até vencer; o {@code SUBSCRIPTION_CREATED} do checkout guardado liga a assinatura (idempotente) e a conciliação cobre o evento perdido. Tudo pelo {@code AsaasFalso}.
 */
class CartaoNoTesteTest extends BaseDaCobranca {

	@Autowired
	private ConciliacaoDoAsaas conciliacao;

	private static String urlDaEquipe(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas/cartao";
	}

	private String tokenDoResponsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	private MvcResult pedirPeloCliente(ClienteCriado c) {
		return enviar("POST", "/api/conta/cobranca/cartao", tokenDoResponsavel(c), (String) null);
	}

	private MvcResult webhook(String corpo) {
		var pedido = MockMvcRequestBuilders.post("/api/asaas/webhook").contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8))
				.header("asaas-access-token", TOKEN);
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	private static String assinaturaCriada(String evento, String assinatura, String cliente, String checkout) {
		return "{\"id\":\"" + evento + "&1\",\"event\":\"SUBSCRIPTION_CREATED\",\"dateCreated\":\"2026-11-20 10:00:00\",\"subscription\":{\"id\":\"" + assinatura
				+ "\",\"customer\":\"" + cliente + "\",\"checkoutSession\":\"" + checkout + "\"}}";
	}

	private String assinaturaNoAsaas(long assinatura) {
		return (String) linhasNaCamada("SELECT asaas_assinatura_id FROM equipe.assinatura WHERE id = ?", assinatura).getFirst().get("asaas_assinatura_id");
	}

	@Test
	void caas1_o_responsavel_gera_o_checkout_recorrente_com_o_cliente_do_asaas_o_vencimento_e_o_valor_da_ligacao() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		var r = pedirPeloCliente(c);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var pedidos = ASAAS.pedidos("POST", "/checkouts");
		assertThat(pedidos).hasSize(1);
		var corpo = pedidos.getFirst().json();
		assertThat(corpo.get("chargeTypes").get(0).asString()).isEqualTo("RECURRENT");
		assertThat(corpo.get("billingTypes").get(0).asString()).isEqualTo("CREDIT_CARD");
		assertThat(corpo.get("customer").asString()).isEqualTo(ASAAS.idDoCliente());
		assertThat(corpo.has("customerData")).as("nunca cliente novo no Asaas").isFalse();
		assertThat(corpo.get("subscription").get("nextDueDate").asString()).isEqualTo("2026-12-05");
		assertThat(corpo.get("subscription").get("cycle").asString()).isEqualTo("MONTHLY");
		assertThat(corpo.get("items").get(0).get("value").decimalValue()).isEqualByComparingTo("297.00");
		assertThat(corpo.get("externalReference").asString()).isEqualTo("dr-checkout-" + id);
		assertThat(corpo.get("minutesToExpire").asInt()).isEqualTo(1440);
		assertThat(ASAAS.quantosClientes()).as("um cliente só").isEqualTo(1);
		assertThat(corpo(r).get("link").asString()).isEqualTo((String) ASAAS.checkout(ASAAS.idsDeCheckouts().getFirst()).get("link"));
		assertThat(corpo(r).get("expira_em").asString()).startsWith("2026-11-21T10:00");
		assertThat(pedidos.getFirst().caminho() + pedidos.getFirst().consulta()).doesNotContain(AsaasFalso_CHAVE());
		assertThat(assinaturaNoAsaas(id)).as("ainda não ligada: o cartão só vale depois do checkout").isNull();
	}

	private static String AsaasFalso_CHAVE() {
		return br.com.confirmia.assistente.base.teste.AsaasFalso.CHAVE;
	}

	@Test
	void caas2_o_link_valido_e_o_mesmo_e_o_vencido_gera_outro() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		var primeira = corpo(pedirPeloCliente(c));
		var segunda = corpo(pedirPeloCliente(c));
		assertThat(segunda.get("link").asString()).isEqualTo(primeira.get("link").asString());
		assertThat(ASAAS.pedidos("POST", "/checkouts")).hasSize(1);
		var daEquipe = corpo(naEquipe("POST", urlDaEquipe(c.clienteId()), null));
		assertThat(daEquipe.get("link").asString()).as("a equipe recebe o mesmo link").isEqualTo(primeira.get("link").asString());
		relogio.avancar(Duration.ofHours(25));
		var nova = corpo(pedirPeloCliente(c));
		assertThat(ASAAS.pedidos("POST", "/checkouts")).hasSize(2);
		assertThat(nova.get("link").asString()).isNotEqualTo(primeira.get("link").asString());
	}

	@Test
	void caas3_e_caas4_o_evento_do_checkout_guardado_liga_a_assinatura_e_repetir_ou_conciliar_nao_muda_nada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(pedirPeloCliente(c))).isEqualTo(200);
		String checkout = ASAAS.idsDeCheckouts().getFirst();
		String sub = ASAAS.pagarCheckout(checkout);
		String cliente = ASAAS.idDoCliente();

		assertThat(status(webhook(assinaturaCriada("evt_teste_s1", sub, cliente, checkout)))).isEqualTo(200);
		esperar("a assinatura ligada pelo checkout", () -> sub.equals(assinaturaNoAsaas(id)));
		assertThat(escalarNaCamada(String.class, "SELECT forma FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("cartao");
		assertThat(escalarNaCamada(Boolean.class, "SELECT cartao_confirmado_em IS NOT NULL FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		assertThat(escalarNaCamada(Long.class, "SELECT valor_no_asaas_centavos FROM equipe.assinatura WHERE id = ?", id)).isEqualTo(MENSAL);
		var pagamentos = linhasNaCamada("SELECT estado, vencimento::text AS vencimento, forma, asaas_assinatura_id FROM equipe.pagamento WHERE assinatura_id = ?", id);
		assertThat(pagamentos).hasSize(1);
		assertThat(pagamentos.getFirst()).containsEntry("estado", "pendente").containsEntry("vencimento", "2026-12-05").containsEntry("forma", "cartao")
				.containsEntry("asaas_assinatura_id", sub);
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		long eventosDaAssinatura = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id);

		// o mesmo evento duas vezes, outro evento da mesma assinatura e a conciliação: nada muda
		assertThat(status(webhook(assinaturaCriada("evt_teste_s1", sub, cliente, checkout)))).isEqualTo(200);
		assertThat(status(webhook(assinaturaCriada("evt_teste_s2", sub, cliente, checkout)))).isEqualTo(200);
		esperar("o segundo evento tratado", () -> escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE estado = 'recebido'") == 0L);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(assinaturaNoAsaas(id)).isEqualTo(sub);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(1L);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id)).isEqualTo(eventosDaAssinatura);
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
	}

	@Test
	void caas4_checkout_desconhecido_e_checkout_pago_sao_gravados_como_ignorados() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(pedirPeloCliente(c))).isEqualTo(200);
		String checkout = ASAAS.idsDeCheckouts().getFirst();
		String alheia = ASAAS.assinaturaDeCheckoutAlheio(ASAAS.idDoCliente());
		assertThat(status(webhook(assinaturaCriada("evt_teste_a1", alheia, ASAAS.idDoCliente(), "chk_de_outro")))).isEqualTo(200);
		assertThat(status(webhook("{\"id\":\"evt_teste_p1&1\",\"event\":\"CHECKOUT_PAID\",\"dateCreated\":\"2026-11-20 10:00:00\",\"checkout\":{\"id\":\"" + checkout
				+ "\",\"externalReference\":\"dr-checkout-" + id + "\"}}"))).isEqualTo(200);
		esperar("o evento do checkout alheio fechado", () -> escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE estado = 'recebido'") == 0L);
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_a1&1'")).isEqualTo("ignorado");
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_p1&1'")).isEqualTo("ignorado");
		assertThat(assinaturaNoAsaas(id)).isNull();
	}

	@Test
	void caas5_o_evento_perdido_a_conciliacao_liga_pelo_checkout_session() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(pedirPeloCliente(c))).isEqualTo(200);
		String sub = ASAAS.pagarCheckout(ASAAS.idsDeCheckouts().getFirst());
		assertThat(assinaturaNoAsaas(id)).isNull();
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(assinaturaNoAsaas(id)).isEqualTo(sub);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cartao_confirmado_em IS NOT NULL FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(1L);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).as("repetir não muda nada").isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(1L);
	}

	@Test
	void caas6_as_recusas_do_cartao_na_equipe_e_no_cliente() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		var semDocumento = clienteComConta("Clínica B", "b@exemplo.com.br");
		assinar(semDocumento.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.conta SET documento = ' ' WHERE cliente_id = ?").params(semDocumento.clienteId()).update());
		var r422 = naEquipe("POST", urlDaEquipe(semDocumento.clienteId()), null);
		assertThat(status(r422)).isEqualTo(422);
		assertThat(detalhe(r422)).isEqualTo("dados_de_cobranca");
		assertThat(ASAAS.pedidos("POST", "/checkouts")).isEmpty();

		var anual = clienteComConta("Clínica C", "c@exemplo.com.br");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + anual.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual", "teste_ate", "2026-12-05")))).isEqualTo(201);
		var rAnual = naEquipe("POST", urlDaEquipe(anual.clienteId()), null);
		assertThat(status(rAnual)).isEqualTo(409);
		assertThat(detalhe(rAnual)).isEqualTo("nao_e_mensal");

		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		var rLigada = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(rLigada)).isEqualTo(409);
		assertThat(detalhe(rLigada)).isEqualTo("ja_ligada");
		assertThat(status(pedirPeloCliente(c))).isEqualTo(409);

		var cancelada = clienteComConta("Clínica D", "d@exemplo.com.br");
		assinar(cancelada.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + cancelada.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "agora"))))
				.isEqualTo(200);
		var rCancelada = naEquipe("POST", urlDaEquipe(cancelada.clienteId()), null);
		assertThat(status(rCancelada)).isEqualTo(409);
		assertThat(detalhe(rCancelada)).isEqualTo("assinatura_cancelada");
		assertThat(ASAAS.pedidos("POST", "/checkouts")).as("nenhuma recusa chegou ao Asaas").isEmpty();
		assertThat(id).isPositive();
	}

	@Test
	void caas6_quem_nao_e_o_responsavel_recebe_403_e_o_ver_como_tambem() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		liberarDaTrocaDeSenha(c);
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(c.clienteId(),
				"INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) VALUES (" + c.clienteId()
						+ ", 'recepcao@exemplo.com.br', 'Recepção', 'scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=', TRUE, FALSE, '2026-01-01', '2026-01-01')");
		long outro = escalarNoCliente(c.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = 'recepcao@exemplo.com.br'");
		var recusa = enviar("POST", "/api/conta/cobranca/cartao", tokenDoUsuarioNoCliente(outro), (String) null);
		assertThat(status(recusa)).isEqualTo(403);
		assertThat(detalhe(recusa)).isEqualTo("responsavel");
		String acesso = corpo(enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "ver"))).get("token").asString();
		assertThat(status(enviar("POST", "/api/conta/cobranca/cartao", acesso, (String) null))).isEqualTo(403);
		assertThat(status(enviar("POST", "/api/conta/cobranca/cartao", null, (String) null))).isEqualTo(401);
		assertThat(ASAAS.pedidos("POST", "/checkouts")).isEmpty();
	}

	@Test
	void caas6_o_cliente_ve_o_botao_do_cartao_so_na_mensal_nao_ligada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		var antes = corpo(obter("/api/conta/cobranca", tokenDoResponsavel(c)));
		assertThat(antes.get("pode_cadastrar_cartao").asBoolean()).isTrue();
		assertThat(antes.get("periodicidade").asString()).isEqualTo("mensal");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		var depois = corpo(obter("/api/conta/cobranca", tokenDoResponsavel(c)));
		assertThat(depois.get("pode_cadastrar_cartao").asBoolean()).isFalse();
		assertThat(depois.get("cobranca_ativa").asBoolean()).isTrue();
	}
}
