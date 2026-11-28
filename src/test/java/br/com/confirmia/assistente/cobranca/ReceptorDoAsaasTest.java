package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ConciliacaoDoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ReprocessoDoAsaas;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.teste.AsaasFalso;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec A, A3, CAA.18 a CAA.24 e CAA.28: o webhook do Asaas. Token em tempo constante, o evento gravado antes do 200, idempotência pelo id do evento (em sequência e ao mesmo tempo), o
 * Asaas como fonte da verdade (o corpo do webhook diz uma coisa, a API outra), fora de ordem, Asaas fora do ar e reprocesso, banco fora, corpo grande, eventos que não usamos, estorno e
 * contestação, conciliação, o corpo some ao tratar e nenhum segredo vai a log, resposta ou banco. Corpos sintéticos (ids {@code evt_teste_*}, {@code pay_teste_*}).
 */
@ExtendWith(OutputCaptureExtension.class)
class ReceptorDoAsaasTest extends BaseDaCobranca {

	private static final String SENTINELA = "SENTINELA-DO-CORPO-DO-WEBHOOK-0001";

	@Autowired
	private ReprocessoDoAsaas reprocesso;
	@Autowired
	private ConciliacaoDoAsaas conciliacao;
	@Autowired
	private List<ParteDoExpurgo> partes;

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

	private static String evento(String id, String tipo, String pagamento, String cliente, String statusDoCorpo) {
		return "{\"id\":\"" + id + "\",\"event\":\"" + tipo + "\",\"dateCreated\":\"2026-11-26 10:00:00\",\"payment\":{\"id\":\"" + pagamento
				+ "\",\"customer\":\"" + cliente
				+ "\",\"status\":\"" + statusDoCorpo + "\",\"value\":1.00,\"dueDate\":\"2020-01-01\",\"description\":\"" + SENTINELA + "\"}}";
	}

	private long eventos(String estado) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE estado = ?", estado);
	}

	private long linhasDoEvento(String id) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE asaas_evento_id = ?", id);
	}

	private String ligarCliente(long cliente) {
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		return ASAAS.idsDeCobrancas().getFirst();
	}

	/** Um cliente ligado no Asaas com a cobrança em aberto de 20/11 e a régua já rodada em 26/11: suspenso. Devolve {cliente, assinatura}. */
	private long[] suspensoPelaRegua() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		ligarCliente(c.clienteId());
		hoje(2026, 11, 26);
		voltaDaRegua();
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
		return new long[]{c.clienteId(), id};
	}

	private long noBancoComoSuperusuario(String sql) {
		return JdbcClient.create(PostgresDeTeste.compartilhado().comoSuperusuario()).sql(sql).query(Long.class).single();
	}

	// --- CAA.18: o token e o 200 antes do tratamento ---

	@Test
	void caa18_sem_token_token_errado_de_outro_tamanho_com_espaco_e_repetido_dao_401_e_nada_e_gravado() {
		String corpo = evento("evt_teste_1", "PAYMENT_RECEIVED", "pay_teste_1", "cus_teste_1", "RECEIVED");
		for (String token : new String[]{null, "errado", TOKEN + "x", TOKEN.substring(1), TOKEN + " ", " " + TOKEN, "", TOKEN.toUpperCase()}) {
			var r = webhook(token, corpo);
			assertThat(status(r)).as("token " + token).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo("Unauthorized");
		}
		var repetido = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post("/api/asaas/webhook").contentType(MediaType.APPLICATION_JSON)
				.content(corpo.getBytes(StandardCharsets.UTF_8)).header("asaas-access-token", TOKEN, TOKEN)));
		assertThat(status(repetido)).as("cabeçalho repetido").isEqualTo(401);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas")).isZero();
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caa18_com_o_token_certo_o_200_sai_com_o_evento_gravado_antes_e_o_tratamento_travado_nao_atrasa() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-20");
		String pagamento = ligarCliente(c.clienteId());
		ASAAS.paga(pagamento, "2026-11-20");
		CountDownLatch trinco = ASAAS.segurarALeituraDaCobranca();
		try {
			var r = webhook(evento("evt_teste_2", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED"));
			assertThat(status(r)).isEqualTo(200);
			assertThat(texto(r)).isEqualTo("{\"ok\":true}");
			assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_2'"))
					.as("gravado antes da resposta").isEqualTo("recebido");
			assertThat(escalarNaCamada(String.class, "SELECT corpo::text FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_2'"))
					.contains("pay_teste");
		}
		finally {
			ASAAS.soltar();
		}
		esperar("evento tratado", () -> eventos("tratado") == 1);
		assertThat(trinco.getCount()).isZero();
	}

	// --- CAA.19: idempotência ---

	@Test
	void caa19_o_mesmo_evento_duas_vezes_em_sequencia_vira_uma_linha_e_uma_leitura_no_asaas() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-20");
		String pagamento = ligarCliente(c.clienteId());
		int antes = ASAAS.pedidos("GET", "/payments/").size();
		String corpo = evento("evt_teste_3", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED");
		assertThat(status(webhook(corpo))).isEqualTo(200);
		assertThat(status(webhook(corpo))).isEqualTo(200);
		esperar("tratado", () -> eventos("tratado") == 1);
		assertThat(linhasDoEvento("evt_teste_3")).isEqualTo(1);
		assertThat(ASAAS.pedidos("GET", "/payments/").size() - antes).as("uma leitura só").isEqualTo(1);
	}

	@Test
	void caa19_o_mesmo_evento_ao_mesmo_tempo_e_um_recebido_vencido_so_e_tomado_por_um_tratador() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-20");
		String pagamento = ligarCliente(c.clienteId());
		int antes = ASAAS.pedidos("GET", "/payments/").size();
		String corpo = evento("evt_teste_4", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED");
		duasEntregasAoMesmoTempo(corpo);
		esperar("tratado", () -> eventos("tratado") == 1);
		assertThat(linhasDoEvento("evt_teste_4")).isEqualTo(1);
		assertThat(ASAAS.pedidos("GET", "/payments/").size() - antes).isEqualTo(1);

		// um recebido que ficou para trás (o tratador sumiu): duas entregas ao mesmo tempo, um tratador só
		var antigo = relogio.instant().minus(Duration.ofHours(1)).atOffset(ZoneOffset.UTC);
		naCamada(j -> j.sql("INSERT INTO equipe.evento_asaas (asaas_evento_id, tipo, asaas_cobranca_id, estado, corpo, tentativas, tentativa_em, recebido_em) "
				+ "VALUES ('evt_teste_5', 'PAYMENT_RECEIVED', ?, 'recebido', '{}'::jsonb, 1, ?, ?)").params(pagamento, antigo, antigo).update());
		int antesDoVencido = ASAAS.pedidos("GET", "/payments/").size();
		duasEntregasAoMesmoTempo(evento("evt_teste_5", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED"));
		esperar("o vencido tratado", () -> eventos("tratado") == 2);
		assertThat(ASAAS.pedidos("GET", "/payments/").size() - antesDoVencido).as("só um dos dois tomou o evento").isEqualTo(1);
		assertThat(escalarNaCamada(Integer.class, "SELECT tentativas FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_5'")).isEqualTo(2);
	}

	private void duasEntregasAoMesmoTempo(String corpo) throws Exception {
		var largada = new CountDownLatch(1);
		var executor = Executors.newFixedThreadPool(2);
		try {
			var a = executor.submit(() -> {
				largada.await();
				return status(webhook(corpo));
			});
			var b = executor.submit(() -> {
				largada.await();
				return status(webhook(corpo));
			});
			largada.countDown();
			assertThat(List.of(a.get(), b.get())).containsExactly(200, 200);
		}
		finally {
			executor.shutdownNow();
		}
	}

	// --- CAA.20: o Asaas é a fonte da verdade, fora de ordem ---

	@Test
	void caa20_o_pagamento_confirmado_reativa_o_cliente_suspenso_e_o_evento_velho_nao_desfaz() {
		long[] s = suspensoPelaRegua();
		String pagamento = ASAAS.idsDeCobrancas().getFirst();
		ASAAS.paga(pagamento, "2026-11-26");
		// o corpo do webhook mente (PENDING, valor 1,00): vale o que a API diz
		assertThat(status(webhook(evento("evt_teste_6", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "PENDING")))).isEqualTo(200);
		esperar("cliente reativado", () -> situacao(s[0]).equals("ativo"));
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.pagamento WHERE asaas_cobranca_id = ?", pagamento)).isEqualTo("pago");
		assertThat(escalarNaCamada(Long.class, "SELECT valor_centavos FROM equipe.pagamento WHERE asaas_cobranca_id = ?", pagamento))
				.as("o valor do Asaas, não o do corpo").isEqualTo(MENSAL);
		assertThat(estadoDaAssinatura(s[1])).isEqualTo("ativa");
		assertThat(escalarNaCamada(Boolean.class, "SELECT cartao_confirmado_em IS NOT NULL FROM equipe.assinatura WHERE id = ?", s[1]))
				.as("o cartão confirmado (A4)").isTrue();
		// chega depois um PAYMENT_OVERDUE velho da mesma cobrança: o Asaas diz RECEIVED, nada muda
		assertThat(status(webhook(evento("evt_teste_7", "PAYMENT_OVERDUE", pagamento, ASAAS.idDoCliente(), "OVERDUE")))).isEqualTo(200);
		esperar("o velho tratado", () -> eventos("tratado") == 2);
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.pagamento WHERE asaas_cobranca_id = ?", pagamento)).isEqualTo("pago");
		assertThat(situacao(s[0])).isEqualTo("ativo");
	}

	// --- CAA.21: Asaas fora do ar, reprocesso, 5ª falha, banco fora, corpo grande ---

	@Test
	void caa21_asaas_fora_do_ar_deixa_o_evento_recebido_e_o_reprocesso_trata_quando_volta() {
		long[] s = suspensoPelaRegua();
		String pagamento = ASAAS.idsDeCobrancas().getFirst();
		ASAAS.paga(pagamento, "2026-11-26");
		ASAAS.responderSempreCom(500, "{}");
		assertThat(status(webhook(evento("evt_teste_8", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED")))).isEqualTo(200);
		esperar("a primeira tentativa", () -> ASAAS.pedidos().stream().anyMatch(p -> p.metodo().equals("GET") && p.caminho().equals("/payments/" + pagamento)));
		assertThat(eventos("recebido")).isEqualTo(1);
		assertThat(situacao(s[0])).isEqualTo("suspenso");
		ASAAS.responderSempreCom(0, "");
		assertThat(ForaDoContexto.chamar(() -> reprocesso.volta())).as("ainda dentro do prazo de 10 min").isZero();
		relogio.avancar(Duration.ofMinutes(11));
		assertThat(ForaDoContexto.chamar(() -> reprocesso.volta())).isEqualTo(1);
		assertThat(eventos("tratado")).isEqualTo(1);
		assertThat(situacao(s[0])).isEqualTo("ativo");
	}

	@Test
	void caa21_na_quinta_falha_o_evento_vira_falhou_com_aviso_a_equipe_e_so_ids_no_log(CapturedOutput saida) {
		long[] s = suspensoPelaRegua();
		String pagamento = ASAAS.idsDeCobrancas().getFirst();
		ASAAS.responderSempreCom(500, "{}");
		assertThat(status(webhook(evento("evt_teste_9", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED")))).isEqualTo(200);
		esperar("a primeira tentativa", () -> ASAAS.pedidos().stream().anyMatch(p -> p.metodo().equals("GET") && p.caminho().equals("/payments/" + pagamento)));
		carteiro.zerar();
		for (int i = 0; i < 4; i++) {
			relogio.avancar(Duration.ofMinutes(11));
			ForaDoContexto.chamar(() -> reprocesso.volta());
		}
		assertThat(eventos("falhou")).isEqualTo(1);
		assertThat(escalarNaCamada(Integer.class, "SELECT tentativas FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_9'")).isEqualTo(5);
		assertThat(carteiro.enviados()).anyMatch(e -> e.assunto().contains("evento do Asaas falhou"));
		assertThat(saida.getAll()).contains("falhou depois de 5 tentativas").doesNotContain(SENTINELA);
		assertThat(situacao(s[0])).isEqualTo("suspenso");
		// a conciliação diária refaz o que o evento perdeu
		ASAAS.responderSempreCom(0, "");
		ASAAS.paga(pagamento, "2026-11-26");
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(situacao(s[0])).isEqualTo("ativo");
	}

	@Test
	void caa21_banco_fora_na_chegada_responde_503_e_o_corpo_grande_da_200_sem_guardar(CapturedOutput saida) {
		naCamada(j -> j.sql("ALTER TABLE equipe.evento_asaas RENAME TO evento_asaas_fora").update());
		try {
			assertThat(status(webhook(evento("evt_teste_10", "PAYMENT_RECEIVED", "pay_teste_1", "cus_teste_1", "RECEIVED")))).isEqualTo(503);
		}
		finally {
			naCamada(j -> j.sql("ALTER TABLE equipe.evento_asaas_fora RENAME TO evento_asaas").update());
		}
		String grande = "{\"id\":\"evt_teste_11\",\"event\":\"PAYMENT_RECEIVED\",\"payment\":{\"id\":\"pay_teste_1\",\"description\":\"" + "x".repeat(70 * 1024)
				+ "\"}}";
		assertThat(status(webhook(grande))).isEqualTo(200);
		assertThat(linhasDoEvento("evt_teste_11")).isZero();
		assertThat(saida.getAll()).contains("acima de 65536 bytes");
		for (String ruim : new String[]{"nao e json", "[]", "{}", "{\"event\":\"PAYMENT_RECEIVED\"}",
				"{\"id\":\"" + "i".repeat(10 * 1024) + "\",\"event\":\"PAYMENT_RECEIVED\",\"payment\":null}"}) {
			assertThat(status(webhook(ruim))).as(ruim.length() > 60 ? "id enorme" : ruim).isEqualTo(200);
		}
		assertThat(eventos("recebido")).as("nada que precise de tratamento ficou").isZero();
	}

	// --- CAA.22 ---

	@Test
	void caa22_evento_que_nao_usamos_e_cliente_desconhecido_ficam_ignorados_o_primeiro_sem_ler_o_asaas() {
		assertThat(status(webhook(evento("evt_teste_12", "PAYMENT_BANK_SLIP_VIEWED", "pay_teste_9", "cus_teste_9", "PENDING")))).isEqualTo(200);
		assertThat(status(webhook("{\"id\":\"evt_teste_13\",\"event\":\"CHECKOUT_VIEWED\",\"checkout\":{\"id\":\"chk_teste_1\"}}"))).isEqualTo(200);
		assertThat(eventos("ignorado")).isEqualTo(2);
		assertThat(ASAAS.pedidos()).as("sem pedido ao Asaas").isEmpty();
		assertThat(escalarNaCamada(String.class, "SELECT coalesce(corpo::text, 'sem corpo') FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_12'"))
				.isEqualTo("sem corpo");
		// a cobrança de um cliente que não conhecemos: ignorado depois da leitura
		String estranha = ASAAS.cobranca("cus_de_outra_conta", null, "RECEIVED", "2026-11-26", "10.00", "PIX");
		assertThat(status(webhook(evento("evt_teste_14", "PAYMENT_RECEIVED", estranha, "cus_de_outra_conta", "RECEIVED")))).isEqualTo(200);
		esperar("ignorado depois da leitura", () -> eventos("ignorado") == 3);
		assertThat(ASAAS.pedidos("GET", "/payments/" + estranha)).hasSize(1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento")).isZero();
	}

	@Test
	void caa22_a_contestacao_marca_contestado_avisa_a_equipe_e_nao_suspende() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		String pagamento = ligarCliente(c.clienteId());
		ASAAS.paga(pagamento, "2026-11-20");
		assertThat(status(webhook(evento("evt_teste_15", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED")))).isEqualTo(200);
		esperar("pago", () -> eventos("tratado") == 1);
		carteiro.zerar();
		ASAAS.status(pagamento, "CHARGEBACK_REQUESTED");
		assertThat(status(webhook(evento("evt_teste_16", "PAYMENT_CHARGEBACK_REQUESTED", pagamento, ASAAS.idDoCliente(), "CHARGEBACK_REQUESTED"))))
				.isEqualTo(200);
		esperar("contestado", () -> eventos("tratado") == 2);
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.pagamento WHERE asaas_cobranca_id = ?", pagamento)).isEqualTo("contestado");
		assertThat(carteiro.enviados()).anyMatch(e -> e.assunto().contains("contestado"));
		hoje(2026, 12, 20);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).as("estorno e contestação não suspendem sozinhos").isNotIn("suspensa", "cancelada");
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
	}

	// --- CAA.23 ---

	@Test
	void caa23_a_conciliacao_aplica_o_pago_sem_nenhum_evento_entregue_e_reativa_o_cliente() {
		long[] s = suspensoPelaRegua();
		ASAAS.paga(ASAAS.idsDeCobrancas().getFirst(), "2026-11-26");
		relogio.definir(LocalDateTime.of(2026, 11, 27, 5, 59));
		assertThat(ForaDoContexto.chamar(() -> conciliacao.sePrecisar())).as("antes das 06:00").isFalse();
		relogio.definir(LocalDateTime.of(2026, 11, 27, 6, 0));
		assertThat(ForaDoContexto.chamar(() -> conciliacao.sePrecisar())).isTrue();
		assertThat(situacao(s[0])).isEqualTo("ativo");
		assertThat(estadoDaAssinatura(s[1])).isEqualTo("ativa");
		assertThat(ForaDoContexto.chamar(() -> conciliacao.sePrecisar())).as("uma vez por dia").isFalse();
		assertThat(eventos("recebido")).isZero();
	}

	// --- CAA.24 e CAA.28 ---

	@Test
	void caa24_o_corpo_some_ao_tratar_nenhum_segredo_vai_ao_log_a_resposta_ou_ao_banco_e_o_expurgo_so_apaga_a_caixa(CapturedOutput saida) {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		String pagamento = ligarCliente(c.clienteId());
		ASAAS.paga(pagamento, "2026-11-20");
		var r = webhook(evento("evt_teste_17", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED"));
		var recusado = webhook("token-errado-sentinela-0002", evento("evt_teste_18", "PAYMENT_RECEIVED", pagamento, ASAAS.idDoCliente(), "RECEIVED"));
		esperar("tratado", () -> eventos("tratado") == 1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE estado = 'tratado' AND corpo IS NULL")).isEqualTo(1);
		String tudo = saida.getAll() + texto(r) + texto(recusado) + texto(naEquipe("GET", "/api/equipe/clientes/" + c.clienteId() + "/cobranca", null));
		for (String segredo : new String[]{TOKEN, AsaasFalso.CHAVE, "token-errado-sentinela-0002", SENTINELA}) {
			assertThat(tudo).as("em log ou resposta").doesNotContain(segredo);
			for (String tabela : List.of("equipe.evento_asaas", "equipe.pagamento", "equipe.evento_da_assinatura", "equipe.assinatura", "equipe.conta",
					"public.painel_auditoria")) {
				assertThat(noBancoComoSuperusuario("SELECT count(*) FROM " + tabela + " t WHERE t::text LIKE '%" + segredo + "%'"))
						.as(segredo + " em " + tabela).isZero();
			}
		}
		// o expurgo: os de mais de 30 dias saem; o histórico de cobrança fica
		var velho = relogio.instant().minus(Duration.ofDays(31)).atOffset(ZoneOffset.UTC);
		naCamada(j -> j.sql(
				"INSERT INTO equipe.evento_asaas (asaas_evento_id, tipo, estado, tentativas, tentativa_em, recebido_em) VALUES ('evt_velho', 'PAYMENT_RECEIVED', 'tratado', 1, ?, ?)")
				.params(velho, velho).update());
		long pagamentos = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento");
		long eventosDaAssinatura = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id);
		var mensagens = partes.stream().filter(p -> p.getClass().getSimpleName().equals("ExpurgoDosEventosDoAsaas"))
				.map(p -> ForaDoContexto.chamar(() -> p.expurgar())).toList();
		assertThat(mensagens.getFirst()).isPresent();
		assertThat(linhasDoEvento("evt_velho")).isZero();
		assertThat(linhasDoEvento("evt_teste_17")).isEqualTo(1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento")).isEqualTo(pagamentos);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id)).isEqualTo(eventosDaAssinatura);
	}

	@Test
	void caa22_um_404_na_leitura_e_falha_do_evento_e_so_deleted_true_cancela_a_cobranca() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-20");
		String pagamento = ligarCliente(c.clienteId());
		// o Asaas não conhece este id (a URL errada daria 404 em tudo): o evento fica recebido, nada vira cancelado
		assertThat(status(webhook(evento("evt_teste_404", "PAYMENT_DELETED", "pay_que_nao_existe", ASAAS.idDoCliente(), "DELETED")))).isEqualTo(200);
		esperar("a leitura", () -> ASAAS.pedidos("GET", "/payments/pay_que_nao_existe").size() >= 1);
		assertThat(eventos("recebido")).isEqualTo(1);
		assertThat(eventos("tratado")).isZero();
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.pagamento WHERE asaas_cobranca_id = ?", pagamento)).isEqualTo("pendente");
		// removida de verdade: o Asaas devolve deleted: true
		ASAAS.remover(pagamento);
		assertThat(status(webhook(evento("evt_teste_del", "PAYMENT_DELETED", pagamento, ASAAS.idDoCliente(), "PENDING")))).isEqualTo(200);
		esperar("cancelado", () -> eventos("tratado") == 1);
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.pagamento WHERE asaas_cobranca_id = ?", pagamento)).isEqualTo("cancelado");
	}

	@Test
	void a_conciliacao_nao_recalcula_cobranca_sem_mudanca_e_a_passagem_do_tempo_fica_com_a_regua() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		ligarCliente(c.clienteId());
		long eventos = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id);
		hoje(2026, 11, 30);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(estadoDaAssinatura(id)).as("o Asaas não mudou nada: quem suspende pelo tempo é a régua").isEqualTo("teste");
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id)).isEqualTo(eventos);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("suspensa");
	}

	@Test
	void caa21_corpo_com_u0000_da_200_ignorado_e_nunca_503() {
		for (String corpo : new String[]{
				"{" + q("id") + ":" + q("evt_teste_nul") + "," + q("event") + ":" + q("PAYMENT_RECEIVED") + "," + q("payment") + ":{" + q("id") + ":"
						+ q("pay_teste_1") + "," + q("description") + ":" + q("a" + BS + "u0000b") + "}}",
				"{" + q("id") + ":" + q("evt_teste_nul2") + "," + q("event") + ":" + q("PAYMENT_RECEIVED") + "," + q("payment") + ":{" + q("id") + ":"
						+ q("pay_teste_1") + "," + q("description") + ":" + q("a" + (char) 0 + "b") + "}}"}) {
			assertThat(status(webhook(corpo))).isEqualTo(200);
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas")).isZero();
	}

	private static final String BS = String.valueOf((char) 92);

	private static String q(String texto) {
		return String.valueOf((char) 34) + texto + (char) 34;
	}
}
