package br.com.confirmia.assistente.agentes;

import static br.com.confirmia.assistente.agentes.PyRepr.repr;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * CA11b.3 e CA11b.4 (D2): a validacao local das quatro ferramentas de pendencia, sem nenhum pedido, com o texto exato do Python
 * (central.py:879-985 e 1019-1080), e o {@code lembrar_em} com o RelogioDeTeste. Ordem: _conferir, validacao local, pedido.
 *
 * <p>
 * Interface de producao esperada: executores {@code central_pendencia_criar}, {@code central_pendencias},
 * {@code central_pendencia_concluir} e {@code central_pendencia_reabrir} em {@code CentralDoCerebro#executores()}, com os
 * argumentos {@code titulo, observacao, prazo, prioridade, lembrar_em}, {@code status, ate} e {@code id}.
 */
@Timeout(300)
class PendenciasValidacaoTest extends BaseDaRotina {

	static final String TITULO_VAZIO = "Informe o título da pendência. (código: RN-101)";
	static final String UMA_LINHA = "Título da pendência inválido: mande numa linha só, sem quebra de linha.";
	static final String CONTROLE = "Título da pendência inválido: tem caractere de controle; mande só o texto.";
	static final String TITULO_SURROGATE = "Título da pendência inválido: o título tem um caractere inválido; mande só o texto.";
	static final String TITULO_LONGO = "O título da pendência pode ter até 200 caracteres (emojis contam como dois). (código: RN-101)";
	static final String OBS_TEXTO = "Observação inválida: mande um texto.";
	static final String OBS_SURROGATE = "Observação inválida: a observação tem um caractere inválido; mande só o texto.";
	static final String OBS_LONGA = "Observação inválida: no máximo 1000 caracteres (emojis contam como dois).";
	static final String RN103 = "O lembrete precisa ser para agora ou depois. (código: RN-103)";

	@BeforeEach
	void relogioDaSpec() {
		// CA11b.4: 2026-10-22T10:00-03:00
		relogio.definir(LocalDateTime.of(2026, 10, 22, 10, 0));
	}

	private String recusa(String nome, Map<String, Object> args) {
		Exception e = falha(nome, args);
		assertThat(ehErroCentral(e)).as("ErroCentral: " + e).isTrue();
		assertThat(ehIncerto(e)).isFalse();
		semPedidos();
		return e.getMessage();
	}

	private String criar(Object... pares) throws Exception {
		return exec("central_pendencia_criar", entrada(pares));
	}

	private JsonNode corpoEnviado() {
		assertThat(central.pedidos()).hasSize(1);
		return primeiroPedido().json();
	}

	// ----------------------------------------------------------------------------------------------------- titulo

	static Stream<Arguments> titulosVaziosOuNaoTexto() {
		return Stream.of(Arguments.of((Object) null), Arguments.of(""), Arguments.of("   "), Arguments.of("\t\n "), Arguments.of(123),
				Arguments.of(List.of("Pagar")), Arguments.of(Map.of("t", 1)), Arguments.of(true), Arguments.of("\u00a0\u2003"),
				Arguments.of("\u2028"), Arguments.of(1.5));
	}

	// port: test_ca19_2_titulo_vazio_ou_nao_texto
	@ParameterizedTest
	@MethodSource("titulosVaziosOuNaoTexto")
	void ca11b_3_titulo_vazio_ou_nao_texto(Object titulo) {
		var a = new LinkedHashMap<String, Object>();
		a.put("titulo", titulo);
		assertThat(recusa("central_pendencia_criar", a)).isEqualTo(TITULO_VAZIO);
	}

	// port: test_ca19_2_titulo_ausente
	@Test
	void ca11b_3_titulo_ausente() {
		assertThat(recusa("central_pendencia_criar", Map.of())).isEqualTo(TITULO_VAZIO);
		assertThat(recusa("central_pendencia_criar", Map.of("observacao", "x"))).isEqualTo(TITULO_VAZIO);
	}

	static Stream<Arguments> tamanhosDoTitulo() {
		return Stream.of(Arguments.of("a".repeat(200), true), Arguments.of("a".repeat(201), false),
				Arguments.of("😀".repeat(100), true), Arguments.of("😀".repeat(101), false),
				Arguments.of("a".repeat(199) + "😀", false), Arguments.of("a".repeat(198) + "😀", true),
				Arguments.of("ç".repeat(200), true), Arguments.of("é".repeat(100), true),
				Arguments.of("é".repeat(100) + "x", false), Arguments.of("  " + "a".repeat(200) + "  ", true),
				Arguments.of("مرحبا שלום ".repeat(18), true), Arguments.of(" " + "a".repeat(200) + " ", true),
				Arguments.of("a".repeat(100_000), false));
	}

	// port: test_ca19_2_tamanho_do_titulo_em_utf16
	@ParameterizedTest
	@MethodSource("tamanhosDoTitulo")
	void ca11b_3_tamanho_do_titulo_em_unidades_utf16(String titulo, boolean ok) throws Exception {
		if (ok) {
			criar("titulo", titulo);
			// o strip do Python (inclui o espaco sem quebra e os separadores Unicode) vem antes de contar
			assertThat(corpoEnviado().get("titulo").asString()).isEqualTo(pyStrip(titulo));
		}
		else {
			assertThat(recusa("central_pendencia_criar", entrada("titulo", titulo))).isEqualTo(TITULO_LONGO);
		}
	}

	static String pyStrip(String s) {
		int i = 0;
		int f = s.length();
		while (i < f && ehEspacoDoPython(s.charAt(i))) {
			i++;
		}
		while (f > i && ehEspacoDoPython(s.charAt(f - 1))) {
			f--;
		}
		return s.substring(i, f);
	}

	static boolean ehEspacoDoPython(char c) {
		return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u0085' || (c >= '\u001c' && c <= '\u001f');
	}

	// port: test_ca19_2_titulo_com_quebra_de_linha
	@ParameterizedTest
	@ValueSource(strings = { "\n", "\r", "\r\n", " ", " ", "\u0085", "\u000b", "\u000c", "\u001c", "\u001d", "\u001e" })
	void ca11b_3_titulo_com_quebra_de_linha_do_splitlines_do_python(String separador) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "Pagar" + separador + "IPVA"))).isEqualTo(UMA_LINHA);
	}

	// port: test_ca19_2_titulo_com_caractere_de_controle
	@ParameterizedTest
	@ValueSource(strings = { "\u0000", "\t", "\u0007", "\u001b", "\u007f", "\u009f", "\u0001", "\u0008" })
	void ca11b_3_titulo_com_caractere_de_controle(String controle) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "Pagar" + controle + "IPVA"))).isEqualTo(CONTROLE);
	}

	// a quebra vem antes do controle: \n e \x1c sao quebra; \x07 e controle (CA11b.3)
	@Test
	void ca11b_3_a_ordem_das_conferencias_do_titulo_e_quebra_depois_controle_depois_surrogate_depois_tamanho() {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "a\n\u0007\uD800" + "b".repeat(300)))).isEqualTo(UMA_LINHA);
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "a\u0007\uD800" + "b".repeat(300)))).isEqualTo(CONTROLE);
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "a\uD800" + "b".repeat(300)))).isEqualTo(TITULO_SURROGATE);
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "a" + "b".repeat(300)))).isEqualTo(TITULO_LONGO);
	}

	// port: test_ca19_2_titulo_com_surrogate_solto_vira_erro_em_portugues
	@ParameterizedTest
	@ValueSource(strings = { "Pagar \uD800 IPVA", "Pagar \uDFFF IPVA", "\uDC00", "Pagar \uD83D", "\uDE00\uD83D" })
	void ca11b_3_titulo_com_surrogate_solto(String titulo) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", titulo))).isEqualTo(TITULO_SURROGATE);
	}

	// port: test_ca19_2_observacao_com_surrogate_solto_vira_erro_em_portugues
	@ParameterizedTest
	@ValueSource(strings = { "obs \uDFFF", "\uD800", "ok \uD83D" })
	void ca11b_3_observacao_com_surrogate_solto(String obs) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "observacao", obs))).isEqualTo(OBS_SURROGATE);
	}

	// port: test_ca19_2_titulo_unicode_rtl_e_invisiveis_passam
	@Test
	void ca11b_3_titulo_unicode_rtl_e_invisiveis_passam_como_vieram() throws Exception {
		String titulo = "Pagar ‮IPVA‬ ação 😀 ‏שלום";
		criar("titulo", titulo);
		assertThat(corpoEnviado().get("titulo").asString()).isEqualTo(titulo);
	}

	// ------------------------------------------------------------------------------------------------ observacao

	static Stream<Arguments> observacoes() {
		return Stream.of(Arguments.of("x".repeat(1000), true), Arguments.of("x".repeat(1001), false),
				Arguments.of("😀".repeat(500), true), Arguments.of("😀".repeat(501), false),
				Arguments.of("linha 1\nlinha 2", true), Arguments.of(123, false), Arguments.of(List.of("a"), false),
				Arguments.of(true, false), Arguments.of(Map.of("a", 1), false), Arguments.of(1.5, false),
				Arguments.of("  " + "x".repeat(1000) + "  ", true), Arguments.of(" " + "x".repeat(1000), true));
	}

	// port: test_ca19_2_observacao_em_utf16
	@ParameterizedTest
	@MethodSource("observacoes")
	void ca11b_3_observacao_em_utf16(Object obs, boolean ok) throws Exception {
		if (ok) {
			criar("titulo", "X", "observacao", obs);
			assertThat(corpoEnviado().get("observacao").asString()).isEqualTo(pyStrip((String) obs));
		}
		else {
			String esperado = obs instanceof String ? OBS_LONGA : OBS_TEXTO;
			assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "observacao", obs))).isEqualTo(esperado);
		}
	}

	// ------------------------------------------------------------------------------------- opcionais vazios

	static Stream<Arguments> vazios() {
		return Stream.of(Arguments.of((Object) null), Arguments.of(""), Arguments.of("   "), Arguments.of("\t"));
	}

	// port: test_criar_opcionais_vazios_nao_vao_no_corpo
	@ParameterizedTest
	@MethodSource("vazios")
	void ca11b_3_opcionais_nulos_ou_so_espaco_nao_vao_no_corpo(Object vazio) throws Exception {
		var a = entrada("titulo", "X", "observacao", vazio, "prazo", vazio, "prioridade", vazio, "lembrar_em", vazio);
		exec("central_pendencia_criar", a);
		assertThat(corpoEnviado().toString()).isEqualTo("{\"titulo\":\"X\"}");
	}

	// ------------------------------------------------------------------------------------------ prazo e ate

	static Stream<Object> datasInvalidas() {
		return Stream.of("2026-02-30", "2026-13-01", "2026-00-10", "22/10/2026", "2026-1-5", "amanhã", "2026-10-22T08:00",
				20261022, "２０２６-10-22", "2026-10-22x", List.of("2026-10-22"), true, 1.5);
	}

	private static String dataInvalida(Object v) {
		return "Data inválida (" + repr(v) + "): use AAAA-MM-DD, uma data que exista (ex.: 2026-03-15).";
	}

	// port: test_ca19_2_prazo_invalido
	@ParameterizedTest
	@MethodSource("datasInvalidas")
	void ca11b_3_prazo_inexistente_ou_malformado(Object prazo) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "prazo", prazo))).isEqualTo(dataInvalida(prazo));
	}

	// port: test_ca19_2_ate_invalido
	@ParameterizedTest
	@MethodSource("datasInvalidas")
	void ca11b_3_ate_inexistente_ou_malformado(Object ate) {
		assertThat(recusa("central_pendencias", entrada("ate", ate))).isEqualTo(dataInvalida(ate));
	}

	// o Python faz strip() antes de conferir: _data_iso com quebra de linha no fim devolve 2026-10-22
	@Test
	void ca11b_3_prazo_com_quebra_de_linha_nas_pontas_e_aparado() throws Exception {
		criar("titulo", "X", "prazo", "2026-10-22\n");
		assertThat(corpoEnviado().get("prazo").asString()).isEqualTo("2026-10-22");
		central.zerar();
		exec("central_pendencias", entrada("ate", "2026-10-22\n"));
		assertThat(primeiroPedido().params().get("ate")).isEqualTo("2026-10-22");
	}

	@Test
	void ca11b_4_lembrar_em_com_quebra_de_linha_nas_pontas_e_aparado() throws Exception {
		criar("titulo", "X", "lembrar_em", "2036-05-25T08:00\n");
		assertThat(corpoEnviado().get("lembrarEm").asString()).isEqualTo("2036-05-25T08:00:00-03:00");
	}

	@Test
	void ca11b_3_prazo_bissexto_e_aparado_vai_no_corpo() throws Exception {
		criar("titulo", "X", "prazo", " 2028-02-29 ");
		assertThat(corpoEnviado().get("prazo").asString()).isEqualTo("2028-02-29");
		central.zerar();
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "prazo", "2027-02-29"))).isEqualTo(dataInvalida("2027-02-29"));
	}

	// ----------------------------------------------------------------------------------------------- prioridade

	// port: test_ca19_2_prioridade_invalida
	@ParameterizedTest
	@MethodSource("prioridadesInvalidas")
	void ca11b_3_prioridade_invalida_com_o_repr_do_python(Object prioridade) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "prioridade", prioridade)))
			.isEqualTo("Prioridade inválida (" + repr(prioridade) + "): use NORMAL ou ALTA.");
	}

	static Stream<Object> prioridadesInvalidas() {
		return Stream.of("urgente", "BAIXA", 1, List.of("ALTA"), "ALTA!", true, "ação", "it's");
	}

	// port: test_ca19_2_prioridade_aceita_minusculas
	@ParameterizedTest
	@ValueSource(strings = { "alta", " Normal ", "ALTA", "normal" })
	void ca11b_3_prioridade_aceita_minusculas_e_espacos(String valor) throws Exception {
		criar("titulo", "X", "prioridade", valor);
		assertThat(corpoEnviado().get("prioridade").asString()).isEqualTo(valor.strip().toUpperCase());
	}

	// ---------------------------------------------------------------------------------------------------- status

	// port: test_ca19_2_status_invalido
	@ParameterizedTest
	@MethodSource("statusInvalidos")
	void ca11b_3_status_invalido_com_o_repr_do_python(Object status) {
		assertThat(recusa("central_pendencias", entrada("status", status)))
			.isEqualTo("Status inválido (" + repr(status) + "): use A_FAZER, FEITO ou todas.");
	}

	static Stream<Object> statusInvalidos() {
		return Stream.of("feitos", "PENDENTE", "A FAZER!", 1, List.of("FEITO"), true, "a  fazer", "TODOS");
	}

	// ------------------------------------------------------------------------------------------------------- id

	static Stream<Arguments> idsInvalidos() {
		var l = new ArrayList<Arguments>();
		for (String nome : List.of("central_pendencia_concluir", "central_pendencia_reabrir")) {
			for (Object id : new Object[] { 0, -1, "abc", "", "7.0", 1.5, true, false, new BigInteger("9223372036854775808"), "٧",
					List.of(7), Map.of("id", 7), "-1", "0", "+7", "7 8", "0x7", "1e3", 1e300, "९" }) {
				l.add(Arguments.of(nome, id));
			}
			l.add(Arguments.of(nome, null));
		}
		return l.stream();
	}

	// port: test_ca19_2_id_invalido
	@ParameterizedTest
	@MethodSource("idsInvalidos")
	void ca11b_3_id_invalido_com_o_repr_do_python(String nome, Object id) {
		var a = new LinkedHashMap<String, Object>();
		a.put("id", id);
		assertThat(recusa(nome, a)).isEqualTo("Id da pendência inválido (" + repr(id)
				+ "): use o número inteiro positivo que aparece na listagem (central_pendencias).");
	}

	@ParameterizedTest
	@ValueSource(strings = { "central_pendencia_concluir", "central_pendencia_reabrir" })
	void ca11b_3_id_ausente_e_invalido_com_none(String nome) {
		assertThat(recusa(nome, Map.of())).isEqualTo("Id da pendência inválido (None): use o número inteiro positivo que aparece na "
				+ "listagem (central_pendencias).");
	}

	static Stream<Arguments> idsValidos() {
		return Stream.of(Arguments.of(7, "7"), Arguments.of("7", "7"), Arguments.of(" 12 ", "12"), Arguments.of(7.0, "7"),
				Arguments.of(Long.MAX_VALUE, "9223372036854775807"), Arguments.of(1, "1"), Arguments.of(" 7 ", "7"));
	}

	// port: test_ca19_2_id_valido_vai_no_caminho
	@ParameterizedTest
	@MethodSource("idsValidos")
	void ca11b_3_id_valido_vai_no_caminho(Object id, String esperado) throws Exception {
		exec("central_pendencia_concluir", entrada("id", id));
		assertThat(primeiroPedido().caminho()).isEqualTo(PREFIXO + "/pendencias/" + esperado + "/concluir");
	}

	// ---------------------------------------------------------------------------------------------------- ordem

	@Test
	void ca11b_3_a_ordem_das_validacoes_do_criar_e_titulo_observacao_prazo_prioridade_lembrar_em() {
		var tudo = entrada("titulo", "", "observacao", 5, "prazo", "x", "prioridade", "x", "lembrar_em", "x");
		assertThat(recusa("central_pendencia_criar", tudo)).isEqualTo(TITULO_VAZIO);
		tudo.put("titulo", "X");
		assertThat(recusa("central_pendencia_criar", tudo)).isEqualTo(OBS_TEXTO);
		tudo.put("observacao", "ok");
		assertThat(recusa("central_pendencia_criar", tudo)).isEqualTo(dataInvalida("x"));
		tudo.put("prazo", "2026-10-30");
		assertThat(recusa("central_pendencia_criar", tudo)).isEqualTo("Prioridade inválida ('x'): use NORMAL ou ALTA.");
		tudo.put("prioridade", "alta");
		assertThat(recusa("central_pendencia_criar", tudo)).startsWith("Horário do lembrete inválido ('x')");
	}

	// port: test_ca19_2_erro_de_validacao_chega_ao_claude_como_is_error
	@Test
	void ca11b_3_erro_de_validacao_chega_ao_modelo_como_is_error_sem_rede() {
		var res = rodarPelaConversa(DONO, mid("VAL"), chamada("central_pendencia_criar", entrada("titulo", "")),
				chamada("central_pendencia_concluir", entrada("id", "abc")), chamada("central_pendencias", entrada("status", "x")));
		assertThat(res).hasSize(3);
		res.forEach(r -> assertThat(ehErro(r)).isTrue());
		assertThat(conteudo(res.get(0))).isEqualTo("Erro: " + TITULO_VAZIO);
		semPedidos();
	}

	// ------------------------------------------------------------------------------------------ lembrar_em (CA11b.4)

	static Stream<Arguments> lembretesValidos() {
		return Stream.of(
				// sem fuso: Sao Paulo
				Arguments.of("2026-10-22T11:00", "2026-10-22T11:00:00-03:00"),
				Arguments.of("2026-10-22 11:00:00", "2026-10-22T11:00:00-03:00"),
				Arguments.of("2036-01-15T08:00", "2036-01-15T08:00:00-03:00"),
				Arguments.of("2036-12-31T23:59:59", "2036-12-31T23:59:59-03:00"),
				Arguments.of("2026-10-22T11:00:00.5", "2026-10-22T11:00:00-03:00"),
				Arguments.of("  2026-10-22T11:00  ", "2026-10-22T11:00:00-03:00"),
				// com fuso: sai como veio, so o separador vira T
				Arguments.of("2026-10-22 14:00:00Z", "2026-10-22T14:00:00Z"),
				Arguments.of("2036-05-25T08:00:00-03:00", "2036-05-25T08:00:00-03:00"),
				Arguments.of("2036-05-25T11:00:00.123456Z", "2036-05-25T11:00:00.123456Z"),
				Arguments.of("2036-05-25T11:00:00.5+00:00", "2036-05-25T11:00:00.5+00:00"),
				Arguments.of("2036-05-25T08:00-03:00", "2036-05-25T08:00-03:00"),
				Arguments.of("2036-05-25T20:00:00+09:00", "2036-05-25T20:00:00+09:00"),
				Arguments.of(" 2036-05-25 08:00:00-03:00 ", "2036-05-25T08:00:00-03:00"),
				Arguments.of("2026-10-23T20:00:00+18:00", "2026-10-23T20:00:00+18:00"),
				Arguments.of("2037-01-01T01:30:00Z", "2037-01-01T01:30:00Z"),
				Arguments.of("2036-12-31T22:30", "2036-12-31T22:30:00-03:00"),
				// exatamente 60 s a frente: nao e menor que agora + 60 s
				Arguments.of("2026-10-22T10:01:00", "2026-10-22T10:01:00-03:00"),
				Arguments.of("2026-10-22T13:01:00Z", "2026-10-22T13:01:00Z"),
				// daqui a 2 minutos passa
				Arguments.of("2026-10-22T10:02:00", "2026-10-22T10:02:00-03:00"), Arguments.of("2026-10-22T13:02:00Z", "2026-10-22T13:02:00Z"));
	}

	// port: test_ca19_3_com_fuso_sai_como_veio, test_ca19_3_com_fuso_e_espaco_vira_t, test_ca19_3_sem_fuso_recebe_sao_paulo,
	// port: test_ca19_3_virada_de_dia_entre_utc_e_sao_paulo, test_ca19_3_lembrete_daqui_a_2_minutos_passa
	@ParameterizedTest
	@MethodSource("lembretesValidos")
	void ca11b_4_lembrar_em_valido_sai_normalizado(String valor, String esperado) throws Exception {
		criar("titulo", "X", "lembrar_em", valor);
		assertThat(corpoEnviado().get("lembrarEm").asString()).isEqualTo(esperado);
	}

	// port: test_ca19_2_lembrete_no_passado_e_rn103_sem_rede, test_ca19_2_lembrete_a_menos_de_60s_e_rn103
	@ParameterizedTest
	@ValueSource(strings = { "2020-01-01T08:00", "2020-01-01T08:00:00Z", "2026-01-01T00:00:00-03:00", "2026-10-22T10:00:30",
			"2026-10-22T10:00:00", "2026-10-22T10:00:59", "2026-10-22T09:59:00", "2026-10-22T13:00:59Z", "2026-10-22T13:00:00Z",
			"2026-10-22T09:00:00-03:00", "2026-10-22T16:00:00+09:00" })
	void ca11b_4_lembrete_no_passado_ou_a_menos_de_60_s_e_rn103_sem_rede(String valor) {
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "lembrar_em", valor))).isEqualTo(RN103);
	}

	// o horario sem fuso e de Sao Paulo, e nao UTC (test_ca19_3_sem_fuso_e_horario_de_sao_paulo_nao_utc)
	// port: test_ca19_3_sem_fuso_e_horario_de_sao_paulo_nao_utc
	@Test
	void ca11b_4_sem_fuso_vale_sao_paulo_e_nao_utc() throws Exception {
		// 12:00 e 2 h a frente em SP; como UTC (10:00Z) seria 3 h atras (13:00Z e agora)
		criar("titulo", "X", "lembrar_em", "2026-10-22T12:00");
		assertThat(corpoEnviado().get("lembrarEm").asString()).isEqualTo("2026-10-22T12:00:00-03:00");
		central.zerar();
		// 08:00 em SP esta 2 h atras: como UTC (08:00Z) tambem, mas 11:00 SP-3h... confere o oposto: 11:00 UTC seria passado
		criar("titulo", "X", "lembrar_em", "2026-10-22T14:00:00Z");
		assertThat(corpoEnviado().get("lembrarEm").asString()).isEqualTo("2026-10-22T14:00:00Z");
		central.zerar();
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "lembrar_em", "2026-10-22T11:00:00Z"))).isEqualTo(RN103);
	}

	static Stream<Object> lembretesInvalidos() {
		return Stream.of("+19:00", "2026-10-22T14:00:00+19:00", "2026-10-22T14:00:00-18:01", "2026-10-23T20:00:00+18:01",
				"2026-13-01T08:00", "amanhã 8h", "amanhã às 8h", "2036-05-25", "2036-05-25T8:00", "2036-05-25T08:00:00+0300",
				"2036-05-25T24:00", "2036-02-30T08:00", "2036-05-25t08:00", "2036-05-25T08:00:00-03:00[America/Sao_Paulo]",
				"2036-06-30T23:59:60Z", "2036-05-25T08:00:00.1234567Z", 20360525, List.of("2036-05-25T08:00"), true,
				"２０３６-05-25T08:00","2036-05-25T08:00:00Z\u0000", "2036-05-25T08:00 -03:00",
				"2036-05-25T08:00:00-03");
	}

	// port: test_ca19_2_lembrar_em_formato_invalido
	@ParameterizedTest
	@MethodSource("lembretesInvalidos")
	void ca11b_4_lembrar_em_ilegivel_ou_com_fuso_acima_de_18_h(Object valor) {
		// repr com o valor ORIGINAL (nao o aparado), como o Python
		assertThat(recusa("central_pendencia_criar", entrada("titulo", "X", "lembrar_em", valor)))
			.isEqualTo("Horário do lembrete inválido (" + repr(valor) + "): use AAAA-MM-DDTHH:MM, no horário de Brasília "
					+ "(ex.: 2026-10-22T08:00), ou com o fuso (2026-10-22T08:00:00-03:00).");
	}

	// ----------------------------------------------------------------------------------------- status valido

	static Stream<Arguments> statusNormalizados() {
		return Stream.of(Arguments.of("feito", "FEITO"), Arguments.of("A_FAZER", "A_FAZER"), Arguments.of("a fazer", "A_FAZER"),
				Arguments.of("todas", "todas"), Arguments.of("TODAS", "todas"), Arguments.of(" Feito ", "FEITO"),
				Arguments.of("a_fazer", "A_FAZER"));
	}

	// port: test_listar_status_normalizado_na_query
	@ParameterizedTest
	@MethodSource("statusNormalizados")
	void ca11b_3_status_normalizado_na_query_com_o_ate(String status, String esperado) throws Exception {
		exec("central_pendencias", entrada("status", status, "ate", "2036-10-22"));
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.params().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList())
			.containsExactly("status=" + esperado, "ate=2036-10-22");
	}
}
