package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import br.com.confirmia.assistente.base.teste.Propaga;
import tools.jackson.databind.JsonNode;

/**
 * CA11a.12 (D13): o desfazer. Por chave, o caminho fica dentro de {@code /registros/}; o último ({@code POST /desfazer-ultimo} sem
 * corpo) tem a memória por mensagem (a reentrega não desfaz de novo), a reserva EM_ANDAMENTO atômica entre threads reais, o
 * bloqueio do turno depois de um desfazer incerto, os desfechos por tipo de falha e a validade de 24 h pelo Monotonico de teste.
 * Cobre os test_r3_*, test_v3_*, test_v4_* e test_v5_* do desfazer.
 */
@Timeout(300)
class CentralDesfazerTest extends BaseDaCentral {

	static final String DESFEITO = "Desfeito na Central: Despesa desfeita.";
	static final String EM_ANDAMENTO = "Esta mesma mensagem já está sendo atendida: o desfazer desta mensagem ainda está em andamento; "
			+ "não desfaça outro sem conferir (central_resumo ou pergunte ao usuário).";
	static final String INCERTO_DA_MEMORIA = "Um desfazer desta mesma mensagem ficou sem resposta da Central: pode ter sido desfeito; "
			+ "confira antes com central_resumo ou com o usuário, e não repita sem isso.";
	static final String BLOQUEIO = "O desfazer anterior pode ter sido feito; confira com central_resumo ou pergunte ao usuário antes de desfazer outro.";
	static final String ATENDIDA = "Esta mesma mensagem já tinha sido atendida; nada novo foi desfeito. ";
	static final String TEXTO_DA_CHAVE = "A chave tem que ser o texto devolvido pela Central no lançamento.";

	private int desfazeres() {
		return central.desfazeresUltimo().size();
	}

	private static boolean incerto(Object o) {
		return o instanceof Throwable t && ehIncerto(t);
	}

	private static boolean erroComum(Object o) {
		return o instanceof Throwable t && ehErroCentral(t) && !ehIncerto(t);
	}

	// --- por chave ---

	static Stream<Arguments> desfazerPorChave() {
		var l = new ArrayList<Arguments>();
		int i = 0;
		for (JsonNode c : CasosDoPython.secao("consultas")) {
			if (c.get("ferramenta").asString().equals("central_desfazer")) {
				l.add(Arguments.of(String.format("%02d %s", i++, c.get("args").toString().replaceAll("\\p{Cntrl}", "?")), c));
			}
		}
		return l.stream();
	}

	// port: test_desfazer_com_chave_maliciosa_fica_em_registros, test_desfazer_chave_numerica_vira_is_error_sem_quebrar, CA11a.12 (chave)
	@ParameterizedTest(name = "{0}")
	@MethodSource("desfazerPorChave")
	void ca11a_12_por_chave_o_caminho_fica_em_registros_e_a_chave_numerica_da_o_texto_de_486(String rotulo, JsonNode caso) throws Exception {
		var a = CasosDoPython.argumentos(caso.get("args"));
		if (!caso.get("erro").isNull()) {
			assertThat(falha("central_desfazer", a).getMessage()).isEqualTo(caso.get("erro").asString());
			semPedidos();
			return;
		}
		exec("central_desfazer", a);
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("DELETE");
		assertThat(p.alvo()).isEqualTo(PREFIXO + caso.get("caminho").asString());
		assertThat(p.alvo()).startsWith(PREFIXO + "/registros/").isNotEqualTo(PREFIXO + "/registros/");
		assertThat(p.alvo()).doesNotContain("..").doesNotContain("?");
		assertThat(p.temHeader("idempotency-key")).isFalse();
	}

	@Test
	void ca11a_12_chave_numerica_pelo_laco_vira_erro_com_o_texto_e_o_laco_segue() {
		var res = rodarPelaConversa(DONO, mid("CNUM"), chamada("central_desfazer", entrada("chave", 123)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: " + TEXTO_DA_CHAVE);
		semPedidos();
	}

	// port: test_desfazer_ja_desfeito
	@Test
	void ca11a_12_ja_desfeito_so_com_o_booleano_true() throws Exception {
		central.roteiro(Resp.json(200, Map.of("descricao", "Despesa", "jaDesfeito", true)),
				Resp.json(200, Map.of("descricao", "Despesa", "jaDesfeito", "true")), Resp.json(200, Map.of("descricao", "Despesa", "jaDesfeito", 1)),
				Resp.json(200, "{}"), Resp.json(200, Map.of("descricao", "  Estudo  ", "jaDesfeito", false)));
		assertThat(exec("central_desfazer", entrada("chave", "K:1"))).isEqualTo("Já estava desfeito na Central: Despesa.");
		assertThat(exec("central_desfazer", entrada("chave", "K:1"))).isEqualTo("Desfeito na Central: Despesa.");
		assertThat(exec("central_desfazer", entrada("chave", "K:1"))).isEqualTo("Desfeito na Central: Despesa.");
		assertThat(exec("central_desfazer", entrada("chave", "K:1"))).isEqualTo("Desfeito na Central: registro.");
		assertThat(exec("central_desfazer", entrada("chave", "K:1"))).isEqualTo("Desfeito na Central: Estudo.");
	}

	@Test
	void ca11a_12_o_ultimo_tambem_diz_ja_desfeito() throws Exception {
		central.roteiro(Resp.json(200, Map.of("descricao", "Despesa", "jaDesfeito", true)));
		assertThat(exec("central_desfazer")).isEqualTo("Já estava desfeito na Central: Despesa.");
	}

	@Test
	void ca11a_12_por_chave_4xx_e_erro_e_incerto_so_em_5xx_timeout_e_queda_com_o_texto_de_desfeito() {
		central.roteiro(Resp.json(404, Map.of("erro", "registro_inexistente", "mensagem", "Registro não encontrado.")), Resp.texto(500, "x"),
				Resp.fechar(), Resp.silencio(), Resp.texto(200, "<html>"));
		var talvez = "pode ter sido desfeito; não repita sem conferir: use central_resumo ou pergunte ao usuário.";
		Exception e404 = falha("central_desfazer", entrada("chave", "K:1"));
		assertThat(e404.getMessage()).isEqualTo("Registro não encontrado.");
		assertThat(ehIncerto(e404)).isFalse();
		Exception e500 = falha("central_desfazer", entrada("chave", "K:1"));
		assertThat(e500.getMessage()).isEqualTo("A Central recusou o pedido (HTTP 500). A Central falhou (HTTP 500): " + talvez);
		assertThat(ehIncerto(e500)).isTrue();
		assertThat(falha("central_desfazer", entrada("chave", "K:1")).getMessage()).isEqualTo("A conexão com a Central caiu no meio do pedido: " + talvez);
		assertThat(falha("central_desfazer", entrada("chave", "K:1")).getMessage()).isEqualTo("A Central não respondeu em 1 s: " + talvez);
		assertThat(falha("central_desfazer", entrada("chave", "K:1")).getMessage()).isEqualTo("A Central devolveu uma resposta ilegível (HTTP 200): " + talvez);
	}

	// port: test_r3_desfazer_com_chave_nao_consome_a_ordem
	@Test
	void ca11a_12_desfazer_por_chave_nao_consome_a_ordem_nem_e_memorizado() {
		String m = mid("DMIX");
		emTurno(m, desfazer(), () -> exec("central_desfazer", entrada("chave", "K:1")), desfazer());
		assertThat(central.pedidos()).hasSize(3);
		emTurno(m, desfazer(), () -> exec("central_desfazer", entrada("chave", "K:1")), desfazer());
		assertThat(desfazeres()).as("os dois desfazer-ultimo ja foram atendidos").isEqualTo(2);
		assertThat(central.pedidos("DELETE", "/registros/K%3A1")).hasSize(2);
	}

	// --- o ultimo, com a memoria por mensagem ---

	// port: test_r3_reentrega_nao_desfaz_de_novo
	@Test
	void ca11a_12_a_reentrega_da_mesma_mensagem_nao_desfaz_de_novo() {
		String m = mid("D1");
		emTurno(m, desfazer());
		Object saida = emTurno(m, desfazer()).getFirst();
		assertThat(desfazeres()).isEqualTo(1);
		assertThat(saida).isEqualTo(ATENDIDA + DESFEITO);
	}

	// port: test_r3_desfaz_os_dois_ultimos_e_reentrega_nao_desfaz_mais
	@Test
	void ca11a_12_desfaz_os_dois_ultimos_desfaz_dois_e_a_reentrega_nenhum() {
		String m = mid("D2");
		var s1 = emTurno(m, desfazer(), desfazer());
		assertThat(desfazeres()).isEqualTo(2);
		assertThat(s1).containsExactly(DESFEITO, DESFEITO);
		var s2 = emTurno(m, desfazer(), desfazer());
		assertThat(desfazeres()).isEqualTo(2);
		assertThat(s2).containsExactly(ATENDIDA + DESFEITO, ATENDIDA + DESFEITO);
		// reentrega pedindo tres: so o terceiro e novo
		emTurno(m, desfazer(), desfazer(), desfazer());
		assertThat(desfazeres()).isEqualTo(3);
	}

	// port: test_r3_isolado_por_mensagem
	@Test
	void ca11a_12_a_memoria_e_isolada_por_mensagem() {
		emTurno(mid("DX"), desfazer());
		emTurno(mid("DY"), desfazer());
		assertThat(desfazeres()).isEqualTo(2);
	}

	// port: test_r3_id_enorme_e_unicode_memorizam_pelo_hash
	@Test
	void ca11a_12_id_enorme_e_unicode_memorizam_pelo_hash() {
		for (String id : List.of("Z".repeat(500) + mid("Z"), "çãõ-😀-" + mid("U"))) {
			emTurno(id, desfazer());
			emTurno(id, desfazer());
		}
		assertThat(desfazeres()).isEqualTo(2);
	}

	// port: test_r3_sem_id_nao_memoriza
	@Test
	void ca11a_12_sem_id_nao_ha_memoria() throws Exception {
		emTurno(null, desfazer());
		emTurno(null, desfazer());
		emTurno("", desfazer());
		exec("central_desfazer"); // fora de turno
		assertThat(desfazeres()).isEqualTo(4);
	}

	// port: test_r3_falha_nao_e_memorizada
	@Test
	void ca11a_12_falha_4xx_nao_e_memorizada() {
		central.roteiro(Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "Nada a desfazer.")));
		String m = mid("DERR");
		var s = emTurno(m, desfazer());
		assertThat(erroComum(s.getFirst())).isTrue();
		var depois = emTurno(m, desfazer());
		assertThat(desfazeres()).isEqualTo(2);
		assertThat(depois.getFirst()).isEqualTo(DESFEITO);
	}

	// port: test_r3_memoria_nao_mistura_com_lancamentos
	@Test
	void ca11a_12_escritas_e_desfazeres_tem_contadores_proprios() {
		String m = mid("DL");
		emTurno(m, lancar(), desfazer(), lancar(Map.of("valor", "1")));
		emTurno(m, lancar(), desfazer(), lancar(Map.of("valor", "1")));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2", m + ":1", m + ":2");
		assertThat(desfazeres()).isEqualTo(1);
	}

	// port: test_r3_ttl_expirado_libera_e_limpa
	@Test
	void ca11a_12_a_memoria_expira_em_24_horas_pelo_monotonico_de_teste() {
		String m = mid("DTTL");
		emTurno(m, desfazer());
		avancarMonotonico(Duration.ofHours(24).minusSeconds(1));
		assertThat(emTurno(m, desfazer()).getFirst()).isEqualTo(ATENDIDA + DESFEITO);
		assertThat(desfazeres()).isEqualTo(1);
		avancarMonotonico(Duration.ofSeconds(2));
		emTurno(mid("OUTRA"), desfazer());
		assertThat(emTurno(m, desfazer()).getFirst()).isEqualTo(DESFEITO);
		assertThat(desfazeres()).isEqualTo(3);
	}

	// port: test_v3_incerto_expira_pelo_ttl
	@Test
	void ca11a_12_o_incerto_tambem_expira_pelo_ttl() {
		central.roteiro(Resp.fechar());
		String m = mid("TTLI");
		emTurno(m, desfazer());
		avancarMonotonico(Duration.ofHours(24).plusSeconds(1));
		assertThat(emTurno(m, desfazer()).getFirst()).isEqualTo(DESFEITO);
		assertThat(desfazeres()).isEqualTo(2);
	}

	// --- incerto bloqueia o proximo do turno ---

	// port: test_v4_desfaz_os_dois_com_o_primeiro_incerto
	@Test
	void ca11a_12_incerto_bloqueia_o_proximo_desfazer_do_turno_e_a_reentrega() {
		central.roteiro(Resp.fechar());
		String m = mid("V4A");
		var s = emTurno(m, desfazer(), desfazer());
		assertThat(incerto(s.get(0))).isTrue();
		assertThat(erroComum(s.get(1))).isTrue();
		assertThat(texto(s.get(1))).isEqualTo(BLOQUEIO);
		assertThat(desfazeres()).isEqualTo(1);
		var s2 = emTurno(m, desfazer(), desfazer());
		assertThat(s2.get(0)).isEqualTo(INCERTO_DA_MEMORIA);
		assertThat(erroComum(s2.get(1))).isTrue();
		assertThat(texto(s2.get(1))).isEqualTo(BLOQUEIO);
		assertThat(desfazeres()).isEqualTo(1);
	}

	// port: test_v4_reentrega_com_o_primeiro_ok_e_o_segundo_incerto
	@Test
	void ca11a_12_reentrega_com_o_primeiro_ok_e_o_segundo_incerto() {
		central.roteiro(Resp.json(200, Map.of("descricao", "Despesa desfeita", "jaDesfeito", false)), Resp.fechar());
		String m = mid("V4B");
		var s = emTurno(m, desfazer(), desfazer(), desfazer());
		assertThat(s.get(0)).isEqualTo(DESFEITO);
		assertThat(incerto(s.get(1))).isTrue();
		assertThat(erroComum(s.get(2))).isTrue();
		assertThat(desfazeres()).isEqualTo(2);
		var s2 = emTurno(m, desfazer(), desfazer(), desfazer());
		assertThat(s2.get(0)).isEqualTo(ATENDIDA + DESFEITO);
		assertThat(s2.get(1)).isEqualTo(INCERTO_DA_MEMORIA);
		assertThat(erroComum(s2.get(2))).isTrue();
		assertThat(desfazeres()).isEqualTo(2);
	}

	// port: test_v4_bloqueio_nao_vaza_para_outro_turno
	@Test
	void ca11a_12_o_bloqueio_nao_vaza_para_outro_turno_nem_para_turno_sem_id() {
		central.roteiro(Resp.fechar());
		emTurno(mid("V4C"), desfazer());
		assertThat(emTurno(mid("V4D"), desfazer()).getFirst()).isEqualTo(DESFEITO);
		assertThat(emTurno(null, desfazer()).getFirst()).isEqualTo(DESFEITO);
	}

	// port: test_v4_bloqueio_em_turno_sem_id
	@Test
	void ca11a_12_o_bloqueio_vale_tambem_no_turno_sem_id() {
		central.roteiro(Resp.fechar());
		var s = emTurno(null, desfazer(), desfazer());
		assertThat(incerto(s.get(0))).isTrue();
		assertThat(erroComum(s.get(1))).isTrue();
		assertThat(desfazeres()).isEqualTo(1);
	}

	// port: test_v4_4xx_e_conexao_recusada_nao_bloqueiam (a recusa de conexao esta em CentralForaDoArTest)
	@Test
	void ca11a_12_4xx_e_redirect_nao_bloqueiam_o_turno() {
		central.roteiro(Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "x")), Resp.vazio(302).com("Location", "/"),
				Resp.json(429, Map.of("erro", "limite_excedido")));
		var s = emTurno(mid("V4E"), desfazer(), desfazer(), desfazer(), desfazer());
		assertThat(s.get(3)).isEqualTo(DESFEITO);
		assertThat(desfazeres()).isEqualTo(4);
	}

	// port: test_v4_desfazer_por_chave_continua_depois_do_incerto
	@Test
	void ca11a_12_desfazer_por_chave_continua_depois_do_incerto() {
		central.roteiro(Resp.fechar());
		var s = emTurno(mid("V4F"), desfazer(), () -> exec("central_desfazer", entrada("chave", "K:1")));
		assertThat(s.get(1)).isEqualTo(DESFEITO);
	}

	// port: test_v4_bloqueio_no_loop_vira_is_error_sem_rede, test_v3_retentativa_no_mesmo_turno_depois_de_incerto_nao_desfaz_outro
	@Test
	void ca11a_12_pelo_laco_a_retentativa_depois_de_incerto_nao_faz_outro_post() {
		central.roteiro(Resp.fechar());
		var res = rodarPelaConversa(DONO, mid("V4G"), chamada("central_desfazer", entrada()), chamada("central_desfazer", entrada()));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(res.stream().map(r -> ehErro(r)).toList()).containsExactly(true, true);
		assertThat(conteudo(res.get(0))).startsWith("Erro: A conexão com a Central caiu no meio do pedido: pode ter sido desfeito;");
		assertThat(conteudo(res.get(1))).isEqualTo("Erro: " + BLOQUEIO);
		assertThat(desfazeres()).isEqualTo(1);
	}

	static Stream<Arguments> desfechosDaReserva() {
		return Stream.of(Arguments.of("429", Resp.json(429, Map.of("erro", "limite_excedido")), false),
				Arguments.of("422", Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "x")), false),
				Arguments.of("404", Resp.texto(404, "nf"), false), Arguments.of("302", Resp.vazio(302).com("Location", "/"), false),
				Arguments.of("400", Resp.json(400, Map.of("erro", "dados_invalidos")), false),
				Arguments.of("409", Resp.json(409, Map.of("erro", "conflito", "mensagem", "x")), false),
				Arguments.of("401", Resp.vazio(401), false), Arguments.of("500", Resp.json(500, Map.of("mensagem", "x")), true),
				Arguments.of("502", Resp.texto(502, "bad"), true), Arguments.of("timeout", Resp.silencio(), true),
				Arguments.of("protocolo", Resp.lixo(), true), Arguments.of("queda", Resp.fechar(), true),
				Arguments.of("200html", Resp.texto(200, "<html>"), true));
	}

	// port: test_v3_desfecho_da_reserva_por_tipo_de_falha, test_v5_4xx_continua_liberando_sem_bloquear
	@ParameterizedTest(name = "{0}")
	@MethodSource("desfechosDaReserva")
	void ca11a_12_o_desfecho_da_reserva_depende_do_tipo_de_falha(String rotulo, Resp falha, boolean fica) {
		central.roteiro(falha);
		String m = mid("RES");
		var s = emTurno(m, desfazer());
		assertThat(s.getFirst()).isInstanceOf(Throwable.class);
		assertThat(incerto(s.getFirst())).isEqualTo(fica);
		// liberada: a reentrega tenta de novo. Incerta: nao chama a Central
		emTurno(m, desfazer());
		assertThat(desfazeres()).isEqualTo(fica ? 1 : 2);
	}

	// port: test_v5_4xx_continua_liberando_sem_bloquear (o turno segue: o segundo desfazer do mesmo turno roda)
	@ParameterizedTest(name = "{0} com id")
	@MethodSource("desfechosDaReserva")
	void ca11a_12_depois_de_4xx_o_proximo_desfazer_do_turno_roda_e_depois_de_incerto_nao(String rotulo, Resp falha, boolean incerto) {
		central.roteiro(falha);
		String m = mid("V5E");
		var s = emTurno(m, desfazer(), desfazer());
		if (incerto) {
			assertThat(desfazeres()).isEqualTo(1);
			assertThat(erroComum(s.get(1))).isTrue();
		}
		else {
			assertThat(erroComum(s.get(0))).isTrue();
			assertThat(s.get(1)).isEqualTo(DESFEITO);
			assertThat(desfazeres()).isEqualTo(2);
			// reentrega: o :1 foi liberado e o :2 esta memorizado
			var r = emTurno(m, desfazer(), desfazer());
			assertThat(desfazeres()).isEqualTo(3);
			assertThat(r.get(1)).isEqualTo(ATENDIDA + DESFEITO);
		}
	}

	// port: test_v5_falha_depois_do_2xx_bloqueia (por um corpo 2xx que nao da para ler: o turno nao pode desfazer outro)
	@Test
	void ca11a_12_falha_depois_do_2xx_bloqueia_o_turno_com_id_e_sem_id() {
		for (String id : new String[]{mid("V5F"), null}) {
			central.zerar();
			central.roteiro(Resp.jsonCru(200, "[".repeat(100_000).getBytes(StandardCharsets.UTF_8)));
			var s = emTurno(id, desfazer(), desfazer());
			assertThat(s.get(0)).isInstanceOf(Throwable.class);
			assertThat(erroComum(s.get(1))).isTrue();
			assertThat(desfazeres()).as("id=" + id).isEqualTo(1);
		}
	}

	// --- concorrencia (threads reais) ---

	private static <T> Future<T> emThread(ExecutorService pool, Callable<T> tarefa) {
		return pool.submit(Propaga.call(tarefa));
	}

	// port: test_v3_em_andamento_responde_sem_chamar_e_depois_libera
	@Test
	void ca11a_12_a_reentrega_durante_o_andamento_recebe_o_texto_de_em_andamento_sem_chamar_a_central() throws Exception {
		var segurar = new CountDownLatch(1);
		central.regra(p -> {
			try {
				segurar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		});
		convDoDono();
		String m = mid("EA");
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			var original = emThread(pool, () -> emTurno(m, desfazer()).getFirst());
			assertThat(central.aguardarPedidos(1, 10)).isTrue();
			var reentrega = emTurno(m, desfazer()).getFirst();
			assertThat(reentrega).isEqualTo(EM_ANDAMENTO);
			segurar.countDown();
			assertThat(original.get(20, TimeUnit.SECONDS)).isEqualTo(DESFEITO);
		}
		finally {
			segurar.countDown();
			pool.shutdownNow();
		}
		assertThat(desfazeres()).isEqualTo(1);
		assertThat(emTurno(m, desfazer()).getFirst()).isEqualTo(ATENDIDA + DESFEITO);
	}

	// port: test_r3_reentrega_simultanea_desfaz_uma_vez_so
	@Test
	void ca11a_12_tres_reentregas_simultaneas_com_threads_reais_fazem_um_pedido_so() throws Exception {
		central.regra(p -> Resp.json(200, Map.of("descricao", "Despesa desfeita", "jaDesfeito", false)).aposDormir(300));
		convDoDono();
		String m = mid("DSIM");
		ExecutorService pool = Executors.newFixedThreadPool(3);
		var largada = new CountDownLatch(1);
		try {
			var futuros = new ArrayList<Future<Object>>();
			for (int i = 0; i < 3; i++) {
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return emTurno(m, desfazer()).getFirst();
				})));
			}
			largada.countDown();
			var saidas = new ArrayList<Object>();
			for (var f : futuros) {
				saidas.add(f.get(30, TimeUnit.SECONDS));
			}
			assertThat(desfazeres()).as("a mesma mensagem entregue 3x ao mesmo tempo desfez %s registros", desfazeres()).isEqualTo(1);
			assertThat(saidas).as("o Python so garante um pedido; as demais saidas ficam no conjunto permitido").isSubsetOf(DESFEITO, EM_ANDAMENTO,
					ATENDIDA + DESFEITO);
			assertThat(saidas.stream().filter(DESFEITO::equals).count()).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
	}

	// port: test_v5_reentrega_em_andamento_bloqueia_o_proximo_desfazer
	@Test
	void ca11a_12_reentrega_em_andamento_bloqueia_o_proximo_desfazer_da_reentrega() throws Exception {
		var segurar = new CountDownLatch(1);
		var chamadas = new AtomicInteger();
		central.regra(p -> {
			if (chamadas.getAndIncrement() == 0) {
				try {
					segurar.await(20, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			}
			return null;
		});
		convDoDono();
		String m = mid("V5");
		ExecutorService pool = Executors.newFixedThreadPool(1);
		try {
			var original = emThread(pool, () -> emTurno(m, desfazer()).getFirst());
			assertThat(central.aguardarPedidos(1, 10)).isTrue();
			var reent = emTurno(m, desfazer(), desfazer());
			assertThat(reent.get(0)).isEqualTo(EM_ANDAMENTO);
			assertThat(erroComum(reent.get(1))).isTrue();
			assertThat(texto(reent.get(1))).isEqualTo(BLOQUEIO);
			segurar.countDown();
			assertThat(original.get(20, TimeUnit.SECONDS)).isEqualTo(DESFEITO);
		}
		finally {
			segurar.countDown();
			pool.shutdownNow();
		}
		assertThat(desfazeres()).isEqualTo(1);
	}

	// port: test_v5_desfaz_os_dois_original_e_reentrega_concorrentes, test_v5_reentrega_bloqueada_nao_bloqueia_o_original
	@Test
	void ca11a_12_o_original_com_tres_desfazeres_segue_enquanto_a_reentrega_fica_bloqueada() throws Exception {
		var segurar = new CountDownLatch(1);
		var chamadas = new AtomicInteger();
		central.regra(p -> {
			if (chamadas.getAndIncrement() == 0) {
				try {
					segurar.await(20, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			}
			return null;
		});
		convDoDono();
		String m = mid("V5C");
		ExecutorService pool = Executors.newFixedThreadPool(1);
		try {
			var original = emThread(pool, () -> emTurno(m, desfazer(), desfazer(), desfazer()));
			assertThat(central.aguardarPedidos(1, 10)).isTrue();
			var reent = emTurno(m, desfazer());
			assertThat(reent.getFirst()).isEqualTo(EM_ANDAMENTO);
			segurar.countDown();
			assertThat(original.get(20, TimeUnit.SECONDS)).containsExactly(DESFEITO, DESFEITO, DESFEITO);
		}
		finally {
			segurar.countDown();
			pool.shutdownNow();
		}
		assertThat(desfazeres()).isEqualTo(3);
	}

	// port: test_v5_desfazer_por_chave_na_reentrega_bloqueada_continua
	@Test
	void ca11a_12_desfazer_por_chave_na_reentrega_bloqueada_continua() throws Exception {
		var segurar = new CountDownLatch(1);
		central.regra(p -> {
			if (p.metodo().equals("POST")) {
				try {
					segurar.await(20, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			}
			return null;
		});
		convDoDono();
		String m = mid("V5D");
		ExecutorService pool = Executors.newFixedThreadPool(1);
		try {
			var original = emThread(pool, () -> emTurno(m, desfazer()).getFirst());
			assertThat(central.aguardarPedidos(1, 10)).isTrue();
			var s = emTurno(m, desfazer(), () -> exec("central_desfazer", entrada("chave", "K:9")));
			assertThat(s.get(0)).isEqualTo(EM_ANDAMENTO);
			assertThat(s.get(1)).isEqualTo(DESFEITO);
			segurar.countDown();
			original.get(20, TimeUnit.SECONDS);
		}
		finally {
			segurar.countDown();
			pool.shutdownNow();
		}
	}

	// port: test_r3_reentrega_simultanea_pelo_webhook
	@Test
	void ca11a_12_reentrega_simultanea_do_mesmo_webhook_desfaz_uma_vez_so() throws Exception {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		central.regra(p -> Resp.json(200, Map.of("descricao", "Despesa desfeita", "jaDesfeito", false)).aposDormir(100));
		claude.regra(p -> CentralIdempotenciaTest.JsonNodeAux.ultimoEhResultado(p) ? Resposta.texto("desfeito")
				: Resposta.ferramenta("t" + System.nanoTime(), "central_desfazer", entrada()));
		String id = mid("REENT");
		ExecutorService pool = Executors.newFixedThreadPool(3);
		var largada = new CountDownLatch(1);
		try {
			var futuros = new ArrayList<Future<Object>>();
			for (int i = 0; i < 3; i++) {
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					postar(msg(DONO, id).texto("desfaz"));
					return null;
				})));
			}
			largada.countDown();
			for (var f : futuros) {
				f.get(30, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		esperarAte(() -> locks.quantos() == 0, 30);
		esperarAte(() -> desfazeres() >= 1, 30);
		dormir(500);
		assertThat(desfazeres()).as("reentrega simultanea do mesmo webhook desfez %s registros", desfazeres()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 8})
	void ca11a_12_muitas_mensagens_diferentes_desfazem_cada_uma_o_seu_sem_misturar_memoria(int n) throws Exception {
		central.regra(p -> Resp.json(200, Map.of("descricao", "Despesa desfeita", "jaDesfeito", false)).aposDormir(10));
		convDoDono();
		ExecutorService pool = Executors.newFixedThreadPool(n);
		var largada = new CountDownLatch(1);
		try {
			var futuros = new ArrayList<Future<Object>>();
			for (int i = 0; i < n; i++) {
				String id = mid("MUITAS");
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return emTurno(id, desfazer()).getFirst();
				})));
			}
			largada.countDown();
			for (var f : futuros) {
				assertThat(f.get(30, TimeUnit.SECONDS)).isEqualTo(DESFEITO);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(desfazeres()).isEqualTo(n);
	}
}
