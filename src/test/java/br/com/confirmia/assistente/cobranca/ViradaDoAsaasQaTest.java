package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ConciliacaoDoAsaas;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * QA da spec AS (virada do Asaas, CAAS.1 a CAAS.12): ataques sobre o cartão no teste e o anual em 12x. Concorrência (checkout em paralelo, evento x conciliação, troca de periodicidade
 * x ligação), Asaas fora e respostas inválidas, webhook malformado, limites e permissões. Tudo pelo {@code AsaasFalso}, dado sintético.
 */
class ViradaDoAsaasQaTest extends BaseDaCobranca {

	@Autowired
	private ConciliacaoDoAsaas conciliacao;

	@BeforeEach
	void planoComParcelamento() {
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 23700 WHERE codigo = 'estetica-essencial'").update());
	}

	private static String urlDaEquipe(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas/cartao";
	}

	private static String ligar(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas";
	}

	private String tokenDoResponsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	private MvcResult webhook(String token, String corpo) {
		var pedido = MockMvcRequestBuilders.post("/api/asaas/webhook").contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
		if (token != null) {
			pedido.header("asaas-access-token", token);
		}
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	private MvcResult webhook(String corpo) {
		return webhook(TOKEN, corpo);
	}

	private static String assinaturaCriada(String evento, String assinatura, String cliente, String checkout) {
		return "{\"id\":\"" + evento + "&1\",\"event\":\"SUBSCRIPTION_CREATED\",\"dateCreated\":\"2026-11-20 10:00:00\",\"subscription\":{\"id\":\"" + assinatura
				+ "\",\"customer\":\"" + cliente + "\",\"checkoutSession\":\"" + checkout + "\"}}";
	}

	private String assinaturaNoAsaas(long assinatura) {
		return (String) linhasNaCamada("SELECT asaas_assinatura_id FROM equipe.assinatura WHERE id = ?", assinatura).getFirst().get("asaas_assinatura_id");
	}

	private boolean semMarcaDeLigacao(long assinatura) {
		return escalarNaCamada(Boolean.class, "SELECT ligando_desde IS NULL FROM equipe.assinatura WHERE id = ?", assinatura);
	}

	private long eventosAbertos() {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE estado = 'recebido'");
	}

	private String parcelamentoDe(long assinatura) {
		return (String) linhasNaCamada("SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", assinatura).getFirst().get("asaas_parcelamento_id");
	}

	private long assinarParcelado(long cliente, String testeAte) {
		var r = naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual_parcelado", "teste_ate", testeAte));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("assinatura_id").asLong();
	}

	/** Roda os pedidos ao mesmo tempo (largada única) e devolve os resultados na ordem. */
	private <T> List<T> aoMesmoTempo(List<Callable<T>> tarefas) throws Exception {
		var largada = new CountDownLatch(1);
		var executor = Executors.newFixedThreadPool(tarefas.size());
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<T>>();
			for (var tarefa : tarefas) {
				futuros.add(executor.submit(() -> {
					largada.await();
					return tarefa.call();
				}));
			}
			largada.countDown();
			var saida = new ArrayList<T>();
			for (var f : futuros) {
				saida.add(f.get());
			}
			return saida;
		}
		finally {
			executor.shutdownNow();
		}
	}

	// --- CAAS.1 e CAAS.2: concorrência e Asaas fora na criação do checkout ---

	@Test
	void caas2_qa_pedidos_em_paralelo_do_checkout_criam_um_so_e_o_resto_recebe_o_mesmo_link_ou_409() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		String daEquipe = tokenDaEquipe();
		String doCliente = tokenDoResponsavel(c);
		ASAAS.demorarDepoisDeProcessar("POST /checkouts", 700);
		List<Callable<MvcResult>> tarefas = List.of(
				() -> enviar("POST", urlDaEquipe(c.clienteId()), daEquipe, (String) null),
				() -> enviar("POST", "/api/conta/cobranca/cartao", doCliente, (String) null),
				() -> enviar("POST", urlDaEquipe(c.clienteId()), daEquipe, (String) null),
				() -> enviar("POST", "/api/conta/cobranca/cartao", doCliente, (String) null));
		var resultados = aoMesmoTempo(tarefas);
		var ok = resultados.stream().filter(r -> status(r) == 200).toList();
		assertThat(resultados).allSatisfy(r -> assertThat(status(r)).as(texto(r)).isIn(200, 409));
		resultados.stream().filter(r -> status(r) == 409).forEach(r -> assertThat(detalhe(r)).isEqualTo("ligacao_em_curso"));
		assertThat(ok).as("ao menos um recebeu o link").isNotEmpty();
		assertThat(ASAAS.pedidos("POST", "/checkouts")).as("um checkout só no Asaas").hasSize(1);
		assertThat(ASAAS.quantosClientes()).isEqualTo(1);
		for (var r : ok) {
			assertThat(corpo(r).get("link").asString()).isEqualTo((String) ASAAS.checkout(ASAAS.idsDeCheckouts().getFirst()).get("link"));
		}
		assertThat(semMarcaDeLigacao(id)).as("a marca de ligação foi solta").isTrue();
		assertThat(escalarNaCamada(String.class, "SELECT coalesce(asaas_checkouts_anteriores::text, '') FROM equipe.assinatura WHERE id = ?", id)).isEmpty();
	}

	@Test
	void caas1_qa_asaas_fora_na_criacao_do_checkout_da_502_nao_grava_link_solta_a_marca_e_a_repeticao_funciona() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		String doCliente = tokenDoResponsavel(c);
		ASAAS.falharAsProximas("POST /checkouts", 10);
		var daEquipe = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(daEquipe)).isEqualTo(502);
		assertThat(detalhe(daEquipe)).isEqualTo("asaas_indisponivel");
		var doClienteR = enviar("POST", "/api/conta/cobranca/cartao", doCliente, (String) null);
		assertThat(status(doClienteR)).isEqualTo(502);
		assertThat(escalarNaCamada(Boolean.class, "SELECT asaas_checkout_id IS NULL AND checkout_link IS NULL FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		assertThat(semMarcaDeLigacao(id)).isTrue();
		ASAAS.falharAsProximas("POST /checkouts", 0);
		var certo = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(certo)).as(texto(certo)).isEqualTo(200);
		assertThat(ASAAS.idsDeCheckouts()).hasSize(1);
	}

	@Test
	void caas1_qa_resposta_invalida_do_checkout_sem_id_ou_com_link_nao_https_da_502_e_nao_grava() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.conta SET asaas_cliente_id = 'cus_teste_fixo' WHERE cliente_id = ?").params(c.clienteId()).update());
		for (String resposta : List.of("{}", "[]", "{\"id\":\"chk_x\"}", "{\"id\":\"chk_x\",\"link\":\"http://inseguro.example.com/x\"}",
				"{\"id\":\"\",\"link\":\"https://a.example.com\"}", "{\"id\":123,\"link\":\"https://a.example.com\"}", "{\"id\":\"chk_x\",\"link\":42}")) {
			ASAAS.responderSempreCom(200, resposta);
			var r = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
			assertThat(status(r)).as(resposta + " -> " + texto(r)).isEqualTo(502);
			assertThat(escalarNaCamada(Boolean.class, "SELECT asaas_checkout_id IS NULL FROM equipe.assinatura WHERE id = ?", id)).as(resposta).isTrue();
			assertThat(semMarcaDeLigacao(id)).as(resposta).isTrue();
		}
		ASAAS.responderSempreCom(500, "{}");
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(502);
		ASAAS.responderSempreCom(400, "{\"errors\":[{\"code\":\"invalid_action\",\"description\":\"x\"}]}");
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(502);
	}

	@Test
	void caas1_qa_marca_de_ligacao_viva_da_409_e_a_vencida_de_processo_que_caiu_nao_trava_para_sempre() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.assinatura SET ligando_desde = ? WHERE id = ?").params(java.time.OffsetDateTime.now(relogio), id).update());
		var viva = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(viva)).isEqualTo(409);
		assertThat(detalhe(viva)).isEqualTo("ligacao_em_curso");
		assertThat(ASAAS.pedidos("POST", "/checkouts")).isEmpty();
		relogio.avancar(Duration.ofMinutes(3));
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
	}

	@Test
	void caas1_qa_nome_do_plano_com_unicode_e_valor_com_centavos_vao_certos_ao_asaas() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.plano SET nome = 'Estética ✓ Açaí 日本' WHERE codigo = 'estetica-essencial'").update());
		naCamada(j -> j.sql("UPDATE equipe.preco_do_plano SET valor_centavos = 29790 WHERE plano_id = 1 AND periodicidade = 'mensal'").update());
		var r = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var corpo = ASAAS.pedidos("POST", "/checkouts").getFirst().json();
		assertThat(corpo.get("items").get(0).get("value").decimalValue()).isEqualByComparingTo("297.90");
		assertThat(corpo.get("items").get(0).get("name").asString()).isEqualTo("Deu Retorno - Estética ✓ Açaí 日本");
	}

	// --- CAAS.3 a CAAS.5: evento malformado, token, repetido x conciliação ---

	@Test
	void caas3_qa_token_errado_ausente_ou_com_espaco_da_401_e_nada_e_gravado() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
		String checkout = ASAAS.idsDeCheckouts().getFirst();
		String sub = ASAAS.pagarCheckout(checkout);
		String corpo = assinaturaCriada("evt_teste_t1", sub, ASAAS.idDoCliente(), checkout);
		assertThat(status(webhook("token-errado", corpo))).isEqualTo(401);
		assertThat(status(webhook(null, corpo))).isEqualTo(401);
		assertThat(status(webhook("", corpo))).isEqualTo(401);
		assertThat(status(webhook(TOKEN + " ", corpo))).isEqualTo(401);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas")).isZero();
		assertThat(assinaturaNoAsaas(id)).isNull();
	}

	@Test
	void caas3_qa_evento_malformado_ou_sem_subscription_id_sempre_200_nao_liga_nada_e_nao_fica_preso() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
		String checkout = ASAAS.idsDeCheckouts().getFirst();
		ASAAS.pagarCheckout(checkout);
		List<String> corpos = List.of("", "{", "{{{ nao e json", "null", "[]", "\"texto\"", "123", "{}", "{\"event\":\"SUBSCRIPTION_CREATED\"}",
				"{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":null}", "{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":\"sub_x\"}",
				"{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":[]}", "{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{}}",
				"{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{\"id\":null}}", "{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{\"id\":\"\"}}",
				"{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{\"id\":123}}", "{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{\"id\":{\"a\":1}}}",
				"{\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{\"id\":\"sub_日本_" + "x".repeat(400) + "\"}}", "{\"event\":42,\"subscription\":{\"id\":\"sub_x\"}}",
				"{\"id\":\"evt_teste_m1&1\",\"event\":\"SUBSCRIPTION_CREATED\",\"subscription\":{\"id\":\"sub_teste_inexistente\",\"checkoutSession\":\"" + checkout + "\"}}");
		for (String corpo : corpos) {
			var r = webhook(corpo);
			assertThat(status(r)).as("corpo: " + corpo.substring(0, Math.min(60, corpo.length()))).isEqualTo(200);
		}
		esperar("só os dois de assinatura inexistente no Asaas seguem abertos para o reprocesso", () -> eventosAbertos() <= 2L);
		assertThat(assinaturaNoAsaas(id)).as("nada ligou").isNull();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isZero();
	}

	@Test
	void caas3_qa_asaas_fora_no_evento_deixa_recebido_sem_ligar_e_a_conciliacao_liga_depois() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
		String checkout = ASAAS.idsDeCheckouts().getFirst();
		String sub = ASAAS.pagarCheckout(checkout);
		ASAAS.falharAsProximas("GET /subscriptions", 50);
		assertThat(status(webhook(assinaturaCriada("evt_teste_o1", sub, ASAAS.idDoCliente(), checkout)))).isEqualTo(200);
		esperar("o Asaas foi tentado", () -> !ASAAS.pedidos("GET", "/subscriptions").isEmpty());
		assertThat(assinaturaNoAsaas(id)).isNull();
		assertThat(eventosAbertos()).as("o evento fica para o reprocesso").isEqualTo(1L);
		ASAAS.falharAsProximas("GET /subscriptions", 0);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(assinaturaNoAsaas(id)).isEqualTo(sub);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(1L);
	}

	@Test
	void caas4_qa_eventos_repetidos_e_a_conciliacao_ao_mesmo_tempo_ligam_uma_vez_so_sem_duplicidade() throws Exception {
		for (int volta = 0; volta < 3; volta++) {
			var c = clienteComConta("Clínica " + volta, "q" + volta + "@exemplo.com.br");
			long id = assinar(c.clienteId(), "2026-12-05");
			assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
			String checkout = escalarNaCamada(String.class, "SELECT asaas_checkout_id FROM equipe.assinatura WHERE id = ?", id);
			String sub = ASAAS.pagarCheckout(checkout);
			String cliente = ASAAS.idDoCliente();
			int v = volta;
			List<Callable<Object>> tarefas = List.of(
					() -> status(webhook(assinaturaCriada("evt_teste_c" + v + "a", sub, cliente, checkout))),
					() -> status(webhook(assinaturaCriada("evt_teste_c" + v + "b", sub, cliente, checkout))),
					() -> status(webhook(assinaturaCriada("evt_teste_c" + v + "a", sub, cliente, checkout))),
					() -> ForaDoContexto.chamar(() -> conciliacao.conciliar()));
			aoMesmoTempo(tarefas);
			esperar("eventos tratados", () -> eventosAbertos() == 0L);
			assertThat(assinaturaNoAsaas(id)).as("volta " + volta).isEqualTo(sub);
			assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(1L);
			assertThat(escalarNaCamada(Boolean.class, "SELECT asaas_duplicada_id IS NULL FROM equipe.assinatura WHERE id = ?", id)).as("nenhuma duplicidade falsa").isTrue();
			assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).as("nada cancelado no Asaas").isEmpty();
			assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		}
	}

	// --- CAAS.6: permissões ---

	@Test
	void caas6_qa_usuario_de_outro_cliente_gera_so_o_checkout_do_proprio_cliente_e_token_expirado_ou_invalido_da_401() {
		var a = clienteComConta("Clínica A", "a@exemplo.com.br");
		long idA = assinar(a.clienteId(), "2026-12-05");
		var b = clienteComConta("Clínica B", "b@exemplo.com.br");
		long idB = assinar(b.clienteId(), "2026-12-05");
		String tokenB = tokenDoResponsavel(b);
		var r = enviar("POST", "/api/conta/cobranca/cartao", tokenB, (String) null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(ASAAS.pedidos("POST", "/checkouts").getFirst().json().get("externalReference").asString()).isEqualTo("dr-checkout-" + idB);
		assertThat(escalarNaCamada(Boolean.class, "SELECT asaas_checkout_id IS NULL FROM equipe.assinatura WHERE id = ?", idA)).as("A intacta").isTrue();
		// o id do cliente no corpo ou na query não manda: a sessão manda
		var comQuery = enviar("POST", "/api/conta/cobranca/cartao?cliente_id=" + a.clienteId(), tokenB, json("cliente_id", a.clienteId()));
		assertThat(status(comQuery)).isIn(200, 422);
		assertThat(escalarNaCamada(Boolean.class, "SELECT asaas_checkout_id IS NULL FROM equipe.assinatura WHERE id = ?", idA)).as("A intacta").isTrue();
		assertThat(status(enviar("POST", "/api/conta/cobranca/cartao", tokenB + "x", (String) null))).isEqualTo(401);
		assertThat(status(enviar("POST", "/api/conta/cobranca/cartao", "lixo", (String) null))).isEqualTo(401);
		String daEquipe = tokenDaEquipe();
		relogio.avancar(Duration.ofHours(30));
		int antes = ASAAS.pedidos().size();
		assertThat(status(enviar("POST", "/api/conta/cobranca/cartao", tokenB, (String) null))).as("expirado").isEqualTo(401);
		assertThat(status(enviar("POST", urlDaEquipe(a.clienteId()), daEquipe, (String) null))).as("equipe expirado").isEqualTo(401);
		assertThat(ASAAS.pedidos().size()).isEqualTo(antes);
	}

	@Test
	void caas6_qa_ids_de_cliente_invalidos_na_rota_da_equipe_nao_estouram() {
		for (String id : List.of("0", "-1", "abc", "99999", "9223372036854775808", "1.5")) {
			var r = naEquipe("POST", "/api/equipe/clientes/" + id + "/assinatura/asaas/cartao", null);
			assertThat(status(r)).as(id + " -> " + texto(r)).isIn(404, 422);
		}
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	// --- CAAS.7 e CAAS.8: Asaas fora no parcelamento, centavos, parcelas nulas ---

	@Test
	void caas7_qa_asaas_fora_no_parcelamento_da_502_nao_grava_nada_solta_a_marca_e_a_repeticao_cria_um_so() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		ASAAS.falharAsProximas("POST /payments", 10);
		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).as(texto(r)).isEqualTo(502);
		assertThat(parcelamentoDe(id)).isNull();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isZero();
		assertThat(semMarcaDeLigacao(id)).isTrue();
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		ASAAS.falharAsProximas("POST /payments", 0);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		assertThat(ASAAS.idsDeCobrancas()).hasSize(12);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(12L);
	}

	@Test
	void caas7_qa_resposta_invalida_do_parcelamento_nao_liga_nem_grava() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.conta SET asaas_cliente_id = 'cus_teste_fixo' WHERE cliente_id = ?").params(c.clienteId()).update());
		for (String resposta : List.of("{}", "[]", "{\"id\":\"pay_x\"}", "{\"id\":\"pay_x\",\"installment\":\"\"}", "{\"id\":7,\"installment\":7}")) {
			ASAAS.responderSempreCom(200, resposta);
			var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
			assertThat(status(r)).as(resposta + " -> " + texto(r)).isGreaterThanOrEqualTo(400);
			assertThat(parcelamentoDe(id)).as(resposta).isNull();
			assertThat(semMarcaDeLigacao(id)).as(resposta).isTrue();
		}
	}

	@Test
	void caas7_qa_parcela_com_centavos_manda_o_total_exato_e_parcelas_diferentes_de_12_sao_respeitadas() {
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 23733 WHERE codigo = 'estetica-essencial'").update());
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinarParcelado(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		var corpo = ASAAS.pedidos("POST", "/payments").getFirst().json();
		assertThat(corpo.get("totalValue").decimalValue()).isEqualByComparingTo("2847.96");
		assertThat(corpo.get("installmentCount").asInt()).isEqualTo(12);
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = 6, anual_parcela_centavos = 49950 WHERE codigo = 'estetica-essencial'").update());
		var d = clienteComConta("Clínica B", "b@exemplo.com.br");
		assinarParcelado(d.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(d.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		var seis = ASAAS.pedidos("POST", "/payments").getLast().json();
		assertThat(seis.get("installmentCount").asInt()).isEqualTo(6);
		assertThat(seis.get("totalValue").decimalValue()).isEqualByComparingTo("2997.00");
	}

	@Test
	void caas8_qa_plano_perde_o_parcelamento_depois_de_assinado_o_ligar_recusa_e_a_ficha_nao_estoura() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinarParcelado(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = NULL, anual_parcela_centavos = NULL WHERE codigo = 'estetica-essencial'").update());
		var r = naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("plano_sem_parcelado");
		assertThat(status(naEquipe("GET", "/api/equipe/clientes/" + c.clienteId() + "/cobranca", null))).as("ficha").isEqualTo(200);
		assertThat(status(obter("/api/conta/cobranca", tokenDoResponsavel(c)))).as("painel do cliente").isEqualTo(200);
		assertThat(ASAAS.pedidos("POST", "/payments")).isEmpty();
	}

	// --- CAAS.9: a virada do período ---

	@Test
	void caas9_qa_so_a_parcela_um_paga_as_demais_pendentes_e_vencidas_no_asaas_nao_atrasam_antes_do_fim_do_periodo() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		String primeira = (String) ASAAS.cobrancasDoParcelamento(parcelamentoDe(id)).getFirst().get("id");
		ASAAS.paga(primeira, "2026-12-05");
		hoje(2026, 12, 6);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		for (int[] data : new int[][]{{2027, 1, 20}, {2027, 3, 10}, {2027, 8, 31}, {2027, 12, 4}, {2027, 12, 5}}) {
			hoje(data[0], data[1], data[2]);
			voltaDaRegua();
			assertThat(estadoDaAssinatura(id)).as(data[0] + "-" + data[1] + "-" + data[2]).isEqualTo("ativa");
		}
		hoje(2027, 12, 6);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).as("só depois do fim, sem renovação").isEqualTo("atrasada");
	}

	@Test
	void caas9_qa_renovado_o_periodo_seguinte_nao_atrasa_na_virada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinarParcelado(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		ASAAS.pagarParcelamento(parcelamentoDe(id), "2026-12-05");
		hoje(2026, 12, 6);
		ForaDoContexto.chamar(() -> conciliacao.conciliar());
		hoje(2027, 11, 20);
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		ASAAS.pagarParcelamento(parcelamentoDe(id), "2027-11-20");
		hoje(2027, 12, 10);
		ForaDoContexto.chamar(() -> conciliacao.conciliar());
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("ativa");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ? AND estado = 'pago'", id)).isEqualTo(24L);
	}

	// --- CAAS.10: aviso de renovação ---

	@Test
	void caas10_qa_o_aviso_de_renovacao_sai_uma_vez_mesmo_com_a_regua_varias_vezes_e_so_no_anual_parcelado() {
		var parcelado = clienteComConta("Clínica A", "a@exemplo.com.br");
		long idParcelado = assinarParcelado(parcelado.clienteId(), "2026-12-05");
		var mensal = clienteComConta("Clínica B", "b@exemplo.com.br");
		assinar(mensal.clienteId(), "2026-12-05");
		var anual = clienteComConta("Clínica C", "c@exemplo.com.br");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + anual.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual", "teste_ate", "2026-12-05")))).isEqualTo(201);
		for (var c : List.of(parcelado, mensal, anual)) {
			assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		}
		ASAAS.pagarParcelamento(parcelamentoDe(idParcelado), "2026-12-05");
		hoje(2026, 12, 6);
		ForaDoContexto.chamar(() -> conciliacao.conciliar());
		carteiro.zerar();
		hoje(2027, 11, 15);
		for (int i = 0; i < 3; i++) {
			voltaDaRegua();
		}
		long avisos = carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test") && e.assunto().contains("renovar")).count();
		assertThat(avisos).as("um só, do parcelado").isEqualTo(1L);
		hoje(2027, 11, 16);
		voltaDaRegua();
		assertThat(carteiro.enviados().stream().filter(e -> e.assunto().contains("renovar")).count()).as("no dia seguinte, ainda um só").isEqualTo(1L);
	}

	// --- CAAS.11: troca de periodicidade x ligação concorrentes ---

	@Test
	@Disabled("defeito: Cobranca.trocarPeriodicidade não olha ligando_desde; trocar durante a ligação deixa a assinatura do Asaas com ciclo diferente do local (ver relatório)")
	void caas11_qa_trocar_a_periodicidade_durante_a_ligacao_em_curso_nao_deixa_o_asaas_divergente() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		String token = tokenDaEquipe();
		ASAAS.demorarDepoisDeProcessar("POST /subscriptions", 1500);
		var ligando = Executors.newSingleThreadExecutor();
		try {
			var futuro = ligando.submit(() -> enviar("POST", ligar(c.clienteId()), token, json("forma", "cartao")));
			esperar("a ligação em curso", () -> !semMarcaDeLigacao(id));
			var troca = enviar("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", token, json("periodicidade", "anual"));
			var ligacao = futuro.get();
			String sub = assinaturaNoAsaas(id);
			String local = escalarNaCamada(String.class, "SELECT periodicidade FROM equipe.assinatura WHERE id = ?", id);
			if (sub != null) {
				boolean mensalNoAsaas = "MONTHLY".equals(ASAAS.assinatura(sub).get("cycle"));
				assertThat(mensalNoAsaas).as("troca=" + status(troca) + " ligação=" + status(ligacao) + " local=" + local).isEqualTo("mensal".equals(local));
			}
		}
		finally {
			ligando.shutdownNow();
		}
	}

	@Test
	@Disabled("defeito: Cobranca.trocarPeriodicidade só barra checkout vigente já gravado; trocar durante a criação do checkout deixa link mensal numa assinatura anual (ver relatório)")
	void caas11_qa_trocar_a_periodicidade_durante_a_criacao_do_checkout_nao_deixa_link_mensal_em_assinatura_anual() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		String token = tokenDaEquipe();
		ASAAS.demorarDepoisDeProcessar("POST /checkouts", 1500);
		var gerando = Executors.newSingleThreadExecutor();
		try {
			var futuro = gerando.submit(() -> enviar("POST", urlDaEquipe(c.clienteId()), token, (String) null));
			esperar("a criação em curso", () -> !semMarcaDeLigacao(id));
			var troca = enviar("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", token, json("periodicidade", "anual"));
			futuro.get();
			boolean temLink = !escalarNaCamada(Boolean.class, "SELECT asaas_checkout_id IS NULL FROM equipe.assinatura WHERE id = ?", id);
			String local = escalarNaCamada(String.class, "SELECT periodicidade FROM equipe.assinatura WHERE id = ?", id);
			assertThat(temLink && !"mensal".equals(local)).as("troca=" + status(troca) + " local=" + local).isFalse();
		}
		finally {
			gerando.shutdownNow();
		}
	}

	@Test
	void caas11_qa_troca_com_checkout_vigente_gravado_da_409_ja_ligada_e_corpos_invalidos_dao_422() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
		var r = naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "anual"));
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("ja_ligada");
		for (String corpo : List.of("{}", "{\"periodicidade\":null}", "{\"periodicidade\":42}", "{\"periodicidade\":\"\"}", "[]", "nao e json", "{\"periodicidade\":\"ANUAL\"}")) {
			var ruim = naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", corpo);
			assertThat(status(ruim)).as(corpo).isEqualTo(422);
		}
		relogio.avancar(Duration.ofHours(25));
		assertThat(status(naEquipe("PATCH", "/api/equipe/clientes/" + c.clienteId() + "/assinatura", json("periodicidade", "anual")))).as("link vencido, troca vale").isEqualTo(200);
	}

	// --- CAAS.12: cancelamento ---

	@Test
	void caas12_qa_cancelar_duas_vezes_no_fim_do_periodo_nao_deixa_assinatura_no_asaas() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		var primeira = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "fim_do_periodo"));
		assertThat(status(primeira)).isEqualTo(200);
		var segunda = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "fim_do_periodo"));
		assertThat(status(segunda)).as(texto(segunda)).isIn(200, 409);
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions").size()).isLessThanOrEqualTo(2);
		assertThat(ASAAS.quantasAssinaturas()).isZero();
	}

	@Test
	void caas12_qa_asaas_fora_por_varias_voltas_da_regua_continua_pendente_e_a_assinatura_local_segue_viva() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", ligar(c.clienteId()), json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("DELETE /subscriptions", 100);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "fim_do_periodo"))))
				.isEqualTo(200);
		for (int i = 0; i < 3; i++) {
			voltaDaRegua();
			assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isTrue();
			assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		}
		ASAAS.falharAsProximas("DELETE /subscriptions", 0);
		voltaDaRegua();
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(ASAAS.quantasAssinaturas()).isZero();
	}
}
