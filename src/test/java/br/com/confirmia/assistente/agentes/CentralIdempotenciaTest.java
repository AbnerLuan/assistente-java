package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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

/**
 * CA11a.8 (D6, D7, garantia 7): a {@code Idempotency-Key} {@code <wa_msg_id>:<n>}: numeração por resposta, reprocessar repete,
 * base (90 caracteres, ASCII visível, SHA-256), reentrega do webhook, retentativa no mesmo turno que reusa a chave pendente, duas
 * conversas concorrentes que não trocam contador nem pendentes, e as respostas 409 chave_reutilizada e Idempotent-Replay.
 */
@Timeout(300)
class CentralIdempotenciaTest extends BaseDaCentral {

	private static String sha(String s) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
	}

	// --- numeração ---

	// port: test_chaves_sequenciais_por_resposta
	@Test
	void ca11a_8_chaves_sequenciais_por_resposta_e_leitura_nao_consome_numero() {
		String m = mid("3EB0ABC");
		rodarPelaConversa(DONO, m, chamada("central_lancar", args("central_lancar")), chamada("central_resumo", entrada()),
				chamada("central_peso", args("central_peso")), chamada("central_estudo", args("central_estudo")));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2", m + ":3");
		for (var p : central.pedidos()) {
			if (p.metodo().equals("GET")) {
				assertThat(p.temHeader("idempotency-key")).isFalse();
			}
		}
	}

	// port: test_reprocessar_a_mesma_mensagem_repete_as_chaves
	@Test
	void ca11a_8_reprocessar_a_mesma_mensagem_repete_as_chaves() {
		String m = mid("MSGREP");
		emTurno(m, lancar(), () -> exec("central_peso", args("central_peso")));
		var primeira = central.chaves();
		central.zerar();
		emTurno(m, lancar(), () -> exec("central_peso", args("central_peso")));
		assertThat(central.chaves()).isEqualTo(primeira).containsExactly(m + ":1", m + ":2");
	}

	// port: test_duas_tool_use_na_mesma_volta_numeradas_em_ordem
	@Test
	void ca11a_8_duas_tool_use_na_mesma_volta_saem_numeradas_na_ordem() {
		String m = mid("M2");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use", Resposta.toolUse("a", "central_lancar", args("central_lancar")),
						Resposta.toolUse("b", "central_peso", args("central_peso"))),
				Resposta.texto("ok"));
		falarMsg(msg(DONO, m).texto("x"));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_sem_id_chave_aleatoria_uuid, test_chave_fora_de_turno_nao_quebra
	@ParameterizedTest
	@ValueSource(strings = {"<nulo>", ""})
	void ca11a_8_sem_id_a_chave_e_32_hex_minusculos_e_cada_turno_e_novo(String id) {
		String mensagem = "<nulo>".equals(id) ? null : id;
		emTurno(mensagem, lancar());
		emTurno(mensagem, lancar());
		var k = central.chavesDasEscritas();
		assertThat(k).hasSize(2).allMatch(x -> x.matches("[0-9a-f]{32}:1"));
		assertThat(k.get(0)).isNotEqualTo(k.get(1));
	}

	@Test
	void ca11a_8_fora_de_turno_cada_chamada_e_um_turno_novo_e_aleatorio() throws Exception {
		exec("central_lancar", args("central_lancar"));
		exec("central_lancar", args("central_lancar"));
		var k = central.chavesDasEscritas();
		assertThat(k).hasSize(2).allMatch(x -> x.matches("[0-9a-f]{32}:1"));
		assertThat(k.get(0)).isNotEqualTo(k.get(1));
	}

	static Stream<Arguments> bases() throws Exception {
		return Stream.of(Arguments.of("A".repeat(90), false), Arguments.of("A".repeat(91), true),
				Arguments.of("X".repeat(100_000), true), Arguments.of("açaí-😀", true),
				Arguments.of("abc def", false), Arguments.of("tab\there", true), Arguments.of("del\u007f", true),
				Arguments.of("é", true), Arguments.of("A".repeat(89) + "é", true), Arguments.of("a:b/c?d=e#f~", false),
				Arguments.of("3EB0" + "F".repeat(20), false), Arguments.of("nova\nlinha", true), Arguments.of(" ", true),
				Arguments.of("​z", true));
	}

	// port: test_id_de_90_caracteres_fica_e_91_vira_hash, test_id_enorme_hash_deterministico_e_dentro_do_limite, test_id_com_unicode_ainda_chega_a_central
	@ParameterizedTest
	@MethodSource("bases")
	void ca11a_8_base_da_chave_90_caracteres_ascii_visivel_ou_sha256(String id, boolean vira) throws Exception {
		emTurno(id, lancar(), lancar(Map.of("valor", "10")));
		var k = central.chavesDasEscritas();
		String base = vira ? sha(id) : id;
		assertThat(k).containsExactly(base + ":1", base + ":2");
		assertThat(k.getFirst().length()).isLessThanOrEqualTo(100);
		assertThat(StandardCharsets.US_ASCII.newEncoder().canEncode(k.getFirst())).as("header so com ASCII").isTrue();
	}

	// port: test_id_enorme_hash_deterministico_e_dentro_do_limite (15 escritas)
	@Test
	void ca11a_8_id_enorme_gera_15_chaves_deterministicas_dentro_do_limite_de_100() {
		String enorme = "X".repeat(100_000);
		var passos = new ArrayList<Passo>();
		for (int i = 0; i < 15; i++) {
			int n = i;
			passos.add(lancar(Map.of("valor", String.valueOf(n + 1))));
		}
		emTurno(enorme, passos.toArray(new Passo[0]));
		var primeira = central.chavesDasEscritas();
		central.zerar();
		emTurno(enorme, passos.toArray(new Passo[0]));
		assertThat(central.chavesDasEscritas()).isEqualTo(primeira).hasSize(15).allMatch(k -> k.length() <= 100);
	}

	@Test
	void ca11a_8_id_com_surrogate_solto_falha_ao_iniciar_o_turno_como_o_encode_do_python() {
		assertThatThrownBy(() -> centralDoCerebro.iniciarTurno("a\uD800b")).isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> centralDoCerebro.iniciarTurno("\uDC00")).isInstanceOf(RuntimeException.class);
		assertThat(central.pedidos()).isEmpty();
	}

	@Test
	void ca11a_8_id_com_emoji_pelo_laco_chega_a_central_com_a_chave_em_hash_e_a_escrita_sai() throws Exception {
		String id = "açaí-😀-" + mid("EMO");
		var res = rodarPelaConversa(DONO, id, chamada("central_lancar", args("central_lancar")));
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(central.chavesDasEscritas()).containsExactly(sha(id) + ":1");
	}

	// port: ContextVar.set/reset do Turno (central.py:139-145)
	@Test
	void ca11a_8_encerrar_o_turno_restaura_o_anterior_como_o_reset_do_contextvar() throws Exception {
		String ext = mid("EXT"), in = mid("INT");
		Object externo = centralDoCerebro.iniciarTurno(ext);
		exec("central_lancar", args("central_lancar"));
		Object interno = centralDoCerebro.iniciarTurno(in);
		exec("central_lancar", args("central_lancar"));
		centralDoCerebro.encerrarTurno(interno);
		exec("central_lancar", args("central_lancar"));
		assertThat(central.chavesDasEscritas()).containsExactly(ext + ":1", in + ":1", ext + ":2");
		centralDoCerebro.encerrarTurno(externo);
		exec("central_lancar", args("central_lancar"));
		assertThat(central.chavesDasEscritas().get(3)).matches("[0-9a-f]{32}:1");
	}

	// port: test_turno_e_resetado_mesmo_quando_claude_falha (o laco roda o encerrarTurno no finally)
	@Test
	void ca11a_8_o_laco_encerra_o_turno_mesmo_quando_a_anthropic_falha_e_o_proximo_turno_comeca_do_um() {
		String f1 = mid("FALHA");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		claude.roteiro(SONNET, Resposta.ferramenta("a", "central_lancar", args("central_lancar")), Resposta.erro(400, "invalid_request_error"));
		falarMsg(msg(DONO, f1).texto("x"));
		assertThat(central.chavesDasEscritas()).containsExactly(f1 + ":1");
		assertThat(textosEnviados()).contains(PROBLEMA);
		String f2 = mid("DEPOIS");
		claude.roteiro(SONNET, Resposta.ferramenta("a", "central_lancar", args("central_lancar")), Resposta.texto("ok"));
		falarMsg(msg(DONO, f2).texto("y"));
		assertThat(central.chavesDasEscritas()).containsExactly(f1 + ":1", f2 + ":1");
	}

	// port: test_webhook_usa_id_da_mensagem_e_reentrega_repete_a_chave
	@Test
	void ca11a_8_pelo_webhook_a_reentrega_da_mesma_mensagem_repete_a_chave() {
		String m = mid("3EB0WEBHOOK");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		for (int i = 0; i < 2; i++) {
			claude.roteiro(SONNET, Resposta.ferramenta("a", "central_lancar", args("central_lancar")), Resposta.texto("lançado"));
			postar(msg(DONO, m).texto("gastei 45,90 no mercado"));
			aquietar();
		}
		var k = central.chavesDasEscritas();
		assertThat(k).isNotEmpty().allMatch(x -> x.equals(m + ":1"));
		assertThat(ultimaResposta()).isEqualTo("lançado");
	}

	// port: test_duas_conversas_concorrentes_nao_misturam_contador
	@Test
	void ca11a_8_tres_respostas_concorrentes_nao_misturam_contadores() throws Exception {
		String a = mid("MSG-A"), b = mid("MSG-B");
		convDoDono();
		central.regra(p -> Resp.json(200, Map.of("descricao", "d", "chave", p.chave())).aposDormir(p.chave().startsWith("MSG-A") ? 12 : 4));
		var resultados = paralelo(escritas(a, 3), escritas(b, 3), escritas(null, 3));
		resultados.forEach(f -> assertThat(f).isNotNull());
		var ks = central.chavesDasEscritas();
		assertThat(ks.stream().filter(k -> k.startsWith(a)).sorted().toList()).containsExactly(a + ":1", a + ":2", a + ":3");
		assertThat(ks.stream().filter(k -> k.startsWith(b)).sorted().toList()).containsExactly(b + ":1", b + ":2", b + ":3");
		var resto = ks.stream().filter(k -> !k.startsWith(a) && !k.startsWith(b)).toList();
		assertThat(resto).hasSize(3);
		assertThat(resto.stream().map(k -> k.substring(0, k.lastIndexOf(':'))).distinct()).hasSize(1);
		assertThat(resto.stream().map(k -> k.substring(k.lastIndexOf(':') + 1)).sorted().toList()).containsExactly("1", "2", "3");
	}

	private Callable<Object> escritas(String id, int n) {
		return () -> {
			var passos = new Passo[n];
			for (int i = 0; i < n; i++) {
				passos[i] = lancar(Map.of("valor", String.valueOf(i + 1)));
			}
			return emTurno(id, passos);
		};
	}

	@SafeVarargs
	private static List<Object> paralelo(Callable<Object>... tarefas) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tarefas.length);
		var largada = new CountDownLatch(1);
		try {
			var futuros = new ArrayList<Future<Object>>();
			for (var t : tarefas) {
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return t.call();
				})));
			}
			largada.countDown();
			var saidas = new ArrayList<Object>();
			for (var f : futuros) {
				saidas.add(f.get(60, TimeUnit.SECONDS));
			}
			return saidas;
		}
		finally {
			pool.shutdownNow();
		}
	}

	// port: test_webhooks_concorrentes_mesma_conversa
	@Test
	void ca11a_8_webhooks_concorrentes_da_mesma_conversa_levam_cada_um_a_chave_da_propria_mensagem() throws Exception {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		claude.regra(p -> {
			return JsonNodeAux.ultimoEhResultado(p) ? Resposta.texto("ok")
					: Resposta.ferramenta("t" + System.nanoTime(), "central_lancar", args("central_lancar"));
		});
		var ids = new ArrayList<String>();
		var tarefas = new ArrayList<Callable<Object>>();
		for (int i = 0; i < 6; i++) {
			String id = mid("ID" + i);
			ids.add(id);
			tarefas.add(() -> {
				postar(msg(DONO, id).texto("gastei"));
				return null;
			});
		}
		paralelo(tarefas.toArray(new Callable[0]));
		esperarAte(() -> central.chavesDasEscritas().size() >= 6 && locks.quantos() == 0, 60);
		assertThat(central.chavesDasEscritas()).containsExactlyInAnyOrderElementsOf(ids.stream().map(i -> i + ":1").toList());
	}

	static final class JsonNodeAux {

		static boolean ultimoEhResultado(ServidorLoopback.Pedido p) {
			var m = p.json().get("messages");
			var ultima = m.get(m.size() - 1).get("content");
			return ultima.isArray() && ultima.size() > 0 && "tool_result".equals(ultima.get(0).path("type").asString());
		}
	}

	// --- retentativa no mesmo turno: a chave pendente (D6) ---

	// port: test_retentativa_apos_timeout_na_mesma_resposta_reusa_a_chave, test_r2_pelo_loop_timeout_e_retentativa_reusam_chave
	@Test
	void ca11a_8_pelo_laco_timeout_e_a_mesma_escrita_de_novo_reusam_a_chave() {
		central.roteiro(Resp.silencio());
		String m = mid("LOOPR2");
		var res = rodarPelaConversa(DONO, m, chamada("central_lancar", args("central_lancar")),
				chamada("central_lancar", com(args("central_lancar"), "valor", 45.9)));
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(conteudo(res.get(0))).contains("pode ter sido gravado");
		assertThat(ehErro(res.get(1))).isFalse();
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_r2_timeout_sucesso_e_corpo_diferente_ganha_chave_nova
	@Test
	void ca11a_8_depois_de_incerto_o_mesmo_corpo_reusa_e_um_corpo_diferente_ganha_chave_nova() {
		central.roteiro(Resp.fechar());
		String m = mid("R2A");
		var s = emTurno(m, lancar(), lancar(), lancar(Map.of("valor", "10,00")));
		assertThat(s.get(0)).isInstanceOf(Throwable.class);
		assertThat(ehIncerto((Throwable) s.get(0))).isTrue();
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1", m + ":2");
	}

	// port: test_r2_timeout_depois_corpo_diferente_e_depois_o_original
	@Test
	void ca11a_8_o_pendente_sobrevive_a_uma_escrita_diferente_no_meio() {
		central.roteiro(Resp.fechar());
		String m = mid("R2B");
		emTurno(m, lancar(), lancar(Map.of("valor", "10,00")), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2", m + ":1");
	}

	// port: test_r2_mesmo_corpo_escrito_de_outro_jeito_reusa_a_chave
	@Test
	void ca11a_8_o_mesmo_corpo_escrito_de_outro_jeito_cai_na_mesma_chave() {
		central.roteiro(Resp.fechar());
		String m = mid("R2C");
		emTurno(m, () -> exec("central_lancar", entrada("tipo", "DESPESA", "valor", "45,90", "categoria", "Mercado")),
				() -> exec("central_lancar", entrada("categoria", "Mercado", "valor", 45.9, "tipo", "DESPESA", "obs", "  ")));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_r2_dois_lancamentos_iguais_com_sucesso_sao_dois_registros
	@Test
	void ca11a_8_dois_lancamentos_iguais_com_sucesso_sao_dois_registros() {
		String m = mid("R2D");
		emTurno(m, lancar(), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2");
	}

	static Stream<Arguments> falhasNaRetentativa() {
		return Stream.of(Arguments.of("503", Resp.texto(503, "Service Unavailable")),
				Arguments.of("500", Resp.json(500, "{\"erro\":\"interno\",\"mensagem\":\"Banco fora\"}")),
				Arguments.of("429", Resp.json(429, "{\"erro\":\"limite_excedido\",\"mensagem\":\"Calma.\"}")),
				Arguments.of("302", Resp.vazio(302).com("Location", "https://servico.exemplo.test/")));
	}

	// port: test_r2_retentativa_que_falha_sem_resposta_da_central_mantem_a_chave
	@ParameterizedTest(name = "{0}")
	@MethodSource("falhasNaRetentativa")
	void ca11a_8_retentativa_que_falha_sem_dizer_nada_sobre_o_original_mantem_a_chave(String rotulo, Resp falha) {
		central.roteiro(Resp.fechar(), falha);
		String m = mid("R2E");
		emTurno(m, lancar(), lancar(), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1", m + ":1");
	}

	// port: test_r2_pendente_nao_vaza_para_conversa_concorrente
	@Test
	void ca11a_8_duas_conversas_concorrentes_nao_trocam_pendentes() throws Exception {
		String ta = mid("TA"), tb = mid("TB");
		convDoDono();
		var primeira = new AtomicBoolean();
		central.regra(p -> {
			if ((ta + ":1").equals(p.chave()) && primeira.compareAndSet(false, true)) {
				return Resp.fechar();
			}
			return Resp.json(200, Map.of("descricao", "d", "chave", p.chave())).aposDormir(2);
		});
		paralelo(() -> emTurno(ta, lancar(), lancar()), () -> emTurno(tb, lancar(), lancar()));
		var ks = central.chavesDasEscritas();
		assertThat(ks.stream().filter(k -> k.startsWith(ta)).toList()).containsExactly(ta + ":1", ta + ":1");
		assertThat(ks.stream().filter(k -> k.startsWith(tb)).sorted().toList()).containsExactly(tb + ":1", tb + ":2");
	}

	static Stream<Arguments> desfechosDaPrimeira() {
		return Stream.of(Arguments.of("500", Resp.json(500, "{\"mensagem\":\"x\"}"), true),
				Arguments.of("503", Resp.texto(503, "x"), true), Arguments.of("429", Resp.json(429, "{\"erro\":\"limite_excedido\"}"), true),
				Arguments.of("timeout", Resp.silencio(), true), Arguments.of("protocolo", Resp.lixo(), true),
				Arguments.of("queda", Resp.fechar(), true), Arguments.of("200html", Resp.texto(200, "<html>"), true),
				Arguments.of("302", Resp.vazio(302).com("Location", "/"), true),
				Arguments.of("422", Resp.json(422, "{\"erro\":\"dados_invalidos\",\"mensagem\":\"x\"}"), false),
				Arguments.of("401", Resp.vazio(401), false), Arguments.of("400", Resp.json(400, "{}"), false),
				Arguments.of("404", Resp.texto(404, "nf"), false),
				Arguments.of("409 outro", Resp.json(409, "{\"erro\":\"conflito\",\"mensagem\":\"x\"}"), false),
				Arguments.of("200 ok", Resp.json(200, "{\"descricao\":\"d\",\"chave\":\"k\"}"), false));
	}

	// port: test_v3_pendente_por_desfecho
	@ParameterizedTest(name = "{0}")
	@MethodSource("desfechosDaPrimeira")
	void ca11a_8_a_chave_fica_pendente_so_quando_o_desfecho_e_desconhecido(String rotulo, Resp primeira, boolean mantem) {
		central.roteiro(primeira);
		String m = mid("PD");
		emTurno(m, lancar(), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", mantem ? m + ":1" : m + ":2");
	}

	// port: test_v3_pendente_some_depois_de_sucesso
	@Test
	void ca11a_8_o_pendente_some_depois_de_um_sucesso() {
		central.roteiro(Resp.texto(503, "x"));
		String m = mid("PS");
		emTurno(m, lancar(), lancar(), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1", m + ":2");
	}

	// port: test_v3_429_seguido_de_422_libera
	@Test
	void ca11a_8_429_seguido_de_422_libera_a_chave() {
		central.roteiro(Resp.json(429, "{\"erro\":\"limite_excedido\"}"), Resp.json(422, "{\"erro\":\"dados_invalidos\",\"mensagem\":\"x\"}"));
		String m = mid("P4");
		emTurno(m, lancar(), lancar(), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1", m + ":2");
	}

	// port: test_v3_varios_pendentes_independentes
	@Test
	void ca11a_8_varios_pendentes_sao_independentes() {
		central.roteiro(Resp.fechar(), Resp.fechar());
		String m = mid("PV");
		emTurno(m, lancar(), lancar(Map.of("valor", "10")), lancar(Map.of("valor", "10")), lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2", m + ":2", m + ":1");
	}

	// port: test_v3_pendente_em_endpoints_diferentes_com_mesmo_corpo
	@Test
	void ca11a_8_pendente_em_endpoints_diferentes_nao_se_mistura() {
		central.roteiro(Resp.fechar());
		String m = mid("PE");
		emTurno(m, () -> exec("central_estudo", entrada("assunto", "x", "minutos", 5)),
				() -> exec("central_refeicao", entrada("kcal", 5)), () -> exec("central_estudo", entrada("assunto", "x", "minutos", 5)));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2", m + ":1");
	}

	@Test
	void ca11a_8_um_e_um_ponto_zero_dao_assinaturas_diferentes_fora_dos_campos_decimais() {
		central.roteiro(Resp.fechar());
		String m = mid("UM");
		emTurno(m, () -> exec("central_estudo", entrada("assunto", "x", "minutos", 5)),
				() -> exec("central_estudo", entrada("assunto", "x", "minutos", 5.0)));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_v4_canonico_mesma_chave_para_formas_equivalentes
	@Test
	void ca11a_8_formas_equivalentes_do_valor_caem_na_mesma_chave() {
		central.roteiro(Resp.fechar(), Resp.fechar(), Resp.fechar());
		String m = mid("V4K");
		emTurno(m, lancar(Map.of("valor", "0,10")), lancar(Map.of("valor", 0.1)), lancar(Map.of("valor", "0.100")),
				lancar(Map.of("valor", "00,1")));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1", m + ":1", m + ":1");
	}

	@Test
	void ca11a_8_o_pendente_de_um_turno_nao_vaza_para_o_turno_seguinte() {
		central.roteiro(Resp.fechar());
		String m1 = mid("T1"), m2 = mid("T2");
		emTurno(m1, lancar());
		emTurno(m2, lancar());
		assertThat(central.chavesDasEscritas()).containsExactly(m1 + ":1", m2 + ":1");
	}

	// --- respostas de escrita (D7) ---

	// port: test_409_chave_reutilizada_vira_ja_estava_lancado
	@Test
	void ca11a_8_409_chave_reutilizada_vale_o_original_com_o_texto_do_python() {
		central.roteiro(Resp.json(409,
				"{\"erro\":\"chave_reutilizada\",\"mensagem\":\"x\",\"original\":{\"descricao\":\"Despesa R$ 10,00 em Mercado\",\"chave\":\"ORIG:1\",\"id\":7}}"));
		var res = rodarPelaConversa(DONO, mid("M409"), chamada("central_lancar", args("central_lancar")));
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(conteudo(res.getFirst())).isEqualTo(
				"Já estava lançado na Central (esta mensagem já tinha sido processada): Despesa R$ 10,00 em Mercado. Chave: ORIG:1. Não lance de novo.");
		assertThat(ultimaResposta()).isEqualTo("pronto");
	}

	static Stream<String> originaisMalformados() {
		return Stream.of("null", "\"texto\"", "[]", "{\"descricao\":null}", "5", "{}", "{\"descricao\":\"  \",\"chave\":\"  \"}",
				"{\"descricao\":7,\"chave\":[1]}", "true");
	}

	// port: test_409_com_original_malformado_nao_quebra
	@ParameterizedTest
	@MethodSource("originaisMalformados")
	void ca11a_8_409_com_original_malformado_usa_o_registro_anterior_e_a_chave_enviada(String original) {
		central.roteiro(Resp.json(409, "{\"erro\":\"chave_reutilizada\",\"original\":" + original + "}"));
		String m = mid("M409B");
		var s = emTurno(m, lancar());
		assertThat(s.getFirst())
				.isEqualTo("Já estava lançado na Central (esta mensagem já tinha sido processada): registro anterior desta mesma mensagem. Chave: "
						+ m + ":1. Não lance de novo.");
	}

	// port: test_409_de_outro_tipo_e_erro
	@Test
	void ca11a_8_outro_409_e_erro() {
		central.roteiro(Resp.json(409, "{\"erro\":\"conflito\",\"mensagem\":\"Mês fechado\"}"),
				Resp.json(409, "{\"mensagem\":\"sem erro\"}"));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("Mês fechado");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("sem erro");
	}

	// port: test_replay_idempotente_diz_ja_estava_lancado
	@ParameterizedTest
	@ValueSource(strings = {"TRUE", "true", "True", "tRuE"})
	void ca11a_8_idempotent_replay_true_sem_diferenciar_maiusculas_diz_ja_estava_lancado(String valor) throws Exception {
		central.roteiro(Resp.json(200, "{\"descricao\":\"Despesa\",\"chave\":\"K:1\"}").com("Idempotent-Replay", valor));
		assertThat(exec("central_lancar", args("central_lancar"))).isEqualTo("Já estava lançado na Central: Despesa. Chave (para central_desfazer): K:1");
	}

	@ParameterizedTest
	@ValueSource(strings = {"false", "yes", "1", "", "verdadeiro"})
	void ca11a_8_outro_valor_de_replay_e_lancamento_novo(String valor) throws Exception {
		central.roteiro(Resp.json(200, "{\"descricao\":\"Despesa\",\"chave\":\"K:1\"}").com("Idempotent-Replay", valor));
		assertThat(exec("central_lancar", args("central_lancar"))).isEqualTo("Lançado na Central: Despesa. Chave (para central_desfazer): K:1");
	}

	@Test
	void ca11a_8_sem_descricao_e_sem_chave_na_resposta_valem_registro_feito_e_a_chave_enviada() {
		central.roteiro(Resp.json(200, "{}"), Resp.json(200, "{\"descricao\":\"  \",\"chave\":7,\"id\":true}"));
		String m = mid("SD");
		var s = emTurno(m, lancar(), lancar(Map.of("valor", "1")));
		assertThat(s.get(0)).isEqualTo("Lançado na Central: registro feito. Chave (para central_desfazer): " + m + ":1");
		assertThat(s.get(1)).isEqualTo("Lançado na Central: registro feito. Chave (para central_desfazer): " + m + ":2");
	}

	@Test
	void ca11a_8_a_descricao_e_a_chave_da_central_vem_com_strip() throws Exception {
		central.roteiro(Resp.json(200, "{\"descricao\":\"  Despesa  \",\"chave\":\"  K:9 \"}"));
		assertThat(exec("central_lancar", args("central_lancar"))).isEqualTo("Lançado na Central: Despesa. Chave (para central_desfazer): K:9");
	}

	// RN-91 de ponta a ponta contra a Central falsa com registros
	@Test
	void ca11a_8_rn91_reentrega_com_o_mesmo_corpo_e_replay_e_com_outro_corpo_e_409_com_o_original() {
		central.simularRegistros(true);
		String m = mid("RN91");
		var primeira = emTurno(m, lancar());
		assertThat(primeira.getFirst()).isEqualTo("Lançado na Central: Registro 1 de /lancamentos. Chave (para central_desfazer): " + m + ":1");
		var reentrega = emTurno(m, lancar());
		assertThat(reentrega.getFirst()).isEqualTo("Já estava lançado na Central: Registro 1 de /lancamentos. Chave (para central_desfazer): " + m + ":1");
		var outro = emTurno(m, lancar(Map.of("valor", "99")));
		assertThat(outro.getFirst()).isEqualTo("Já estava lançado na Central (esta mensagem já tinha sido processada): Registro 1 de /lancamentos. Chave: "
				+ m + ":1. Não lance de novo.");
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1", m + ":1", m + ":1");
	}
}
