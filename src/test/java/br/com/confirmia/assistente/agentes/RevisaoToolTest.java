package br.com.confirmia.assistente.agentes;

import static br.com.confirmia.assistente.agentes.PyRepr.repr;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11b.6 (D3, central.py:853-874): {@code central_revisao}, so consulta. Mes padrao (o anterior a {@code hoje()} do Clock, de
 * janeiro dezembro do ano anterior), 404 {@code revisao_inexistente}, competencia invalida sem rede, sem Idempotency-Key, sem
 * consumir numero do turno e sem marcar como enviada.
 *
 * <p>
 * Interface de producao esperada: executor {@code central_revisao(competencia)} em {@code CentralDoCerebro#executores()}.
 */
@Timeout(300)
class RevisaoToolTest extends BaseDaRotina {

	static final String INEXISTENTE_09 = "A revisão de 09/2026 ainda não existe: ela é gerada quando o mês é fechado no Fluxo da Central.";

	private String revisao(Object competencia) throws Exception {
		var a = new java.util.LinkedHashMap<String, Object>();
		a.put("competencia", competencia);
		return exec("central_revisao", a);
	}

	// port: test_ca34_6_devolve_o_texto_do_mes_pedido
	@Test
	void ca11b_6_devolve_o_texto_do_mes_pedido_com_um_get_sem_chave() throws Exception {
		falsa.porCompetencia.put("2026-09", rev());
		assertThat(revisao("2026-09")).isEqualTo(TEXTO_REV);
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(PREFIXO + "/revisoes/2026-09");
		assertThat(p.query()).isEmpty();
		assertThat(p.temHeader("idempotency-key")).isFalse();
	}

	// port: test_ca34_6_nao_marca_como_enviada_nem_mexe_no_banco, test_ca34_7_o_caminho_da_ferramenta_e_so_o_get_da_competencia
	@Test
	void ca11b_6_nao_marca_como_enviada_nem_mexe_no_banco() throws Exception {
		falsa.porCompetencia.put("2026-09", rev());
		revisao("2026-09");
		assertThat(central.pedidos()).allMatch(p -> p.metodo().equals("GET"));
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(reservasRev()).isZero();
		assertThat(reservas()).isZero();
		assertThat(mensagensEnviadas()).isZero();
		assertThat(envios()).isEmpty();
	}

	static Stream<Arguments> mesPadrao() {
		return Stream.of(Arguments.of(LocalDateTime.of(2026, 10, 15, 12, 0), "2026-09"),
				Arguments.of(LocalDateTime.of(2026, 1, 15, 12, 0), "2025-12"), Arguments.of(LocalDateTime.of(2027, 1, 1, 0, 0), "2026-12"),
				Arguments.of(LocalDateTime.of(2027, 1, 31, 23, 59), "2026-12"), Arguments.of(LocalDateTime.of(2027, 2, 1, 0, 0), "2027-01"),
				Arguments.of(LocalDateTime.of(2026, 12, 31, 23, 59), "2026-11"), Arguments.of(LocalDateTime.of(2024, 3, 31, 12, 0), "2024-02"),
				Arguments.of(LocalDateTime.of(2000, 1, 15, 12, 0), "1999-12"), Arguments.of(LocalDateTime.of(2026, 3, 1, 0, 0), "2026-02"));
	}

	// port: test_ca34_6_mes_padrao_e_o_anterior
	@ParameterizedTest
	@MethodSource("mesPadrao")
	void ca11b_6_sem_competencia_vale_o_mes_anterior_a_hoje_do_clock(LocalDateTime hoje, String esperado) throws Exception {
		relogio.definir(hoje);
		falsa.porCompetencia.put(esperado, rev(esperado, GERADA, "T " + esperado, false));
		assertThat(exec("central_revisao")).isEqualTo("T " + esperado);
		assertThat(primeiroPedido().caminho()).isEqualTo(PREFIXO + "/revisoes/" + esperado);
	}

	// port: test_ca34_6_competencia_vazia_vale_o_mes_padrao
	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "\n", "\t  " })
	void ca11b_6_competencia_vazia_ou_so_espaco_vale_o_mes_padrao(String vazio) throws Exception {
		relogio.definir(LocalDateTime.of(2027, 1, 10, 12, 0));
		falsa.porCompetencia.put("2026-12", rev("2026-12", GERADA, "dezembro", false));
		assertThat(revisao(vazio)).isEqualTo("dezembro");
		central.zerar();
		central.regra(falsa::atender);
		falsa.porCompetencia.put("2026-12", rev("2026-12", GERADA, "dezembro", false));
		assertThat(revisao(null)).isEqualTo("dezembro");
		assertThat(primeiroPedido().caminho()).isEqualTo(PREFIXO + "/revisoes/2026-12");
	}

	// port: test_ca34_6_competencia_com_espacos_e_aparada
	@Test
	void ca11b_6_competencia_com_espacos_e_aparada() throws Exception {
		falsa.porCompetencia.put("2026-09", rev());
		assertThat(revisao(" 2026-09 ")).isEqualTo(TEXTO_REV);
		assertThat(primeiroPedido().caminho()).isEqualTo(PREFIXO + "/revisoes/2026-09");
	}

	// port: test_ca34_6_404_revisao_inexistente_vira_mensagem, test_ca34_6_404_revisao_inexistente_em_janeiro_do_mes_padrao
	@Test
	void ca11b_6_404_revisao_inexistente_vira_a_mensagem_do_python() throws Exception {
		assertThat(revisao("2026-09")).isEqualTo(INEXISTENTE_09);
		relogio.definir(LocalDateTime.of(2027, 1, 10, 12, 0));
		assertThat(exec("central_revisao")).isEqualTo("A revisão de 12/2026 ainda não existe: ela é gerada quando o mês é fechado "
				+ "no Fluxo da Central.");
	}

	// port: test_ca34_6_404_de_outro_tipo_nao_vira_a_mensagem_de_revisao
	@ParameterizedTest
	@ValueSource(strings = { "{\"erro\":\"nao_encontrado\",\"mensagem\":\"Rota desconhecida\"}", "{}", "{\"erro\":5}", "[]" })
	void ca11b_6_404_de_outro_tipo_da_o_texto_de_ainda_nao_disponivel(String corpo) throws Exception {
		central.roteiro(Resp.jsonCru(404, corpo.getBytes()));
		assertThat(revisao("2026-09")).isEqualTo("Essa consulta ainda não está disponível na Central.");
	}

	@Test
	void ca11b_6_404_sem_corpo_json_tambem_e_ainda_nao_disponivel() throws Exception {
		central.roteiro(Resp.texto(404, "not found"));
		assertThat(revisao("2026-09")).isEqualTo("Essa consulta ainda não está disponível na Central.");
	}

	static Stream<Object> competenciasInvalidas() {
		return Stream.of("2026-13", "2026-00", "2026-9", "26-09", "2026-09-01", "../etc", "..", "2026-09/../..", "2026/09",
				"2026-09/enviada", "2026-09?x=1", "setembro", "9", 202609, List.of("2026-09"), Map.of("a", 1), true, "２０２６-09",
				"2026-09\u0000", "2026-09#", "%2e%2e", "2026-09\r\nX: y", 1.5, "٢٠٢٦-٠٩");
	}

	// port: test_ca34_6_competencia_invalida_recusa_sem_chamar_a_central
	@ParameterizedTest
	@MethodSource("competenciasInvalidas")
	void ca11b_6_competencia_invalida_recusa_sem_rede(Object competencia) {
		var a = new java.util.LinkedHashMap<String, Object>();
		a.put("competencia", competencia);
		Exception e = falha("central_revisao", a);
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo("Competência inválida (" + repr(competencia)
				+ "): use AAAA-MM, com o mês de 01 a 12 (ex.: 2026-03).");
		semPedidos();
	}

	// port: test_ca34_6_competencia_invalida_pelo_loop_vira_is_error_sem_rede
	@Test
	void ca11b_6_competencia_invalida_pelo_laco_vira_is_error_sem_rede() {
		var res = rodarPelaConversa(DONO, mid("REVINV"), chamada("central_revisao", entrada("competencia", "../x")));
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(conteudo(res.get(0))).startsWith("Erro: Competência inválida ('../x')");
		semPedidos();
	}

	static Stream<Supplier<Resp>> falhas() {
		return Stream.<Supplier<Resp>>of(Resp::silencio, Resp::fechar, () -> Resp.json(500, Map.of("erro", "interno")),
				() -> Resp.bytes(200, "text/html", "<html>x</html>".getBytes()),
				() -> Resp.json(401, Map.of("erro", "token_invalido")), () -> Resp.vazio(302).com("Location", "/x"),
				() -> Resp.jsonCru(200, "[]".getBytes()), Resp::lixo, Resp::corpoCortado,
				() -> Resp.json(500, Map.of("erro", "interno", "mensagem", "falhou com Bearer " + TOKEN)));
	}

	// port: test_ca34_6_central_com_falha_vira_erro_em_portugues, test_ca34_6_erro_com_token_ecoado_nao_volta
	@ParameterizedTest
	@MethodSource("falhas")
	void ca11b_6_central_com_falha_vira_erro_em_portugues_sem_o_token(Supplier<Resp> falha) {
		central.roteiro(falha.get());
		Exception e = falha("central_revisao", entrada("competencia", "2026-09"));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).as("leitura nunca e incerta").isFalse();
		assertThat(e.getMessage()).isNotBlank().doesNotContain(TOKEN);
	}

	@Test
	void ca11b_6_o_rotulo_do_log_e_so_o_endpoint_sem_a_competencia() {
		central.roteiro(Resp.silencio());
		falha("central_revisao", entrada("competencia", "2026-09"));
		assertThat(log.linhas().stream().filter(l -> l.startsWith("WARNING Central ")).toList())
			.containsExactly("WARNING Central GET /revisoes/{competencia}: sem resposta em 1 s");
	}

	// port: test_ca34_6_token_ecoado_no_texto_nao_volta
	@Test
	void ca11b_6_token_ecoado_no_texto_da_revisao_nao_volta() throws Exception {
		falsa.porCompetencia.put("2026-09", rev("2026-09", GERADA, "Revisão Bearer " + TOKEN, false));
		assertThat(revisao("2026-09")).doesNotContain(TOKEN);
	}

	static Stream<Arguments> semTexto() {
		return Stream.of(Arguments.of("{}"), Arguments.of("{\"texto\":null}"), Arguments.of("{\"texto\":\"\"}"),
				Arguments.of("{\"texto\":\"  \"}"), Arguments.of("{\"texto\":5}"), Arguments.of("{\"texto\":[\"a\"]}"));
	}

	// port: test_ca34_6_sem_texto_devolve_aviso
	@ParameterizedTest
	@MethodSource("semTexto")
	void ca11b_6_sem_texto_devolve_o_aviso(String corpo) throws Exception {
		central.roteiro(Resp.jsonCru(200, corpo.getBytes()));
		assertThat(revisao("2026-09")).isEqualTo("A Central não devolveu o texto dessa revisão.");
	}

	// port: test_ca34_6_texto_de_1500_com_emoji_volta_inteiro
	@Test
	void ca11b_6_texto_de_1500_caracteres_com_emoji_volta_inteiro() throws Exception {
		String texto = "Revisão 😀 ação مرحبا‮ שלום\n".repeat(100).substring(0, 1500).strip();
		falsa.porCompetencia.put("2026-09", rev("2026-09", GERADA, "  " + texto + "  ", false));
		assertThat(revisao("2026-09")).isEqualTo(texto);
		String enorme = "R".repeat(100_000) + "😀";
		falsa.porCompetencia.put("2026-09", rev("2026-09", GERADA, enorme, false));
		assertThat(revisao("2026-09")).isEqualTo(enorme);
	}

	// port: test_ca34_6_pelo_loop_do_agente
	@Test
	void ca11b_6_pelo_laco_do_agente_devolve_o_texto_e_nao_marca() {
		falsa.porCompetencia.put("2026-09", rev());
		var res = rodarPelaConversa(DONO, mid("REVLACO"), chamada("central_revisao", entrada("competencia", "2026-09")));
		assertThat(oferecidas()).contains("central_revisao");
		assertThat(ehErro(res.get(0))).isFalse();
		assertThat(conteudo(res.get(0))).isEqualTo(TEXTO_REV);
		assertThat(marcacoesDeRevisao()).isZero();
	}

	// port: test_ca34_6_sem_idempotency_key_e_sem_consumir_numeracao_do_turno
	@Test
	void ca11b_6_sem_idempotency_key_e_sem_consumir_numeracao_do_turno() {
		falsa.porCompetencia.put("2026-09", rev());
		String m = mid("MIDREV");
		rodarPelaConversa(DONO, m, chamada("central_revisao", entrada("competencia", "2026-09")),
				chamada("central_pendencia_criar", entrada("titulo", "X")));
		assertThat(central.pedidos()).hasSize(2);
		assertThat(pedido(0).temHeader("idempotency-key")).isFalse();
		assertThat(pedido(1).chave()).isEqualTo(m + ":1");
	}

	@Test
	void ca11b_6_dois_get_seguidos_sao_independentes_sem_cache() throws Exception {
		falsa.porCompetencia.put("2026-09", rev());
		revisao("2026-09");
		falsa.porCompetencia.put("2026-09", rev("2026-09", GERADA, "atualizado", true));
		assertThat(revisao("2026-09")).isEqualTo("atualizado");
		assertThat(central.pedidos()).hasSize(2);
	}

	// dono por outro numero e fora da conversa: ja coberto em PendenciasCentralTest; aqui a lista de todos os nomes da 11b
	@ParameterizedTest
	@ValueSource(strings = { "central_revisao" })
	void ca11b_6_o_cabecalho_de_autorizacao_e_o_bearer_do_token(String nome) throws Exception {
		falsa.porCompetencia.put("2026-09", rev());
		exec(nome, entrada("competencia", "2026-09"));
		assertThat(primeiroPedido().header("authorization")).isEqualTo("Bearer " + TOKEN);
		List<String> nomes = new ArrayList<>(central.pedidos().stream().map(p -> p.metodo()).toList());
		assertThat(nomes).containsExactly("GET");
	}
}
