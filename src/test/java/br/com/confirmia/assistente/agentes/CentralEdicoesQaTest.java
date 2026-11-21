package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.11 (ataques à spec 47): porte de {@code test_qa_spec47.py} (61 funções). Ids, {@code limpar}, valores, textos
 * (UTF-16, controle, surrogate), pendência, conta nova, compra, DELETE, idempotência, respostas estranhas da Central, token,
 * autorização e entradas hostis em todos os campos. {@code test_ca47_6_conexao_recusada_diz_que_nada_foi_enviado} está em
 * CentralForaDoArTest, que itera as 37.
 */
@Timeout(300)
class CentralEdicoesQaTest extends BaseDaCentral11c {

	static final List<String> NOVAS = CentralEdicoesTest.NOVAS_47;
	static final BigInteger DOIS_63 = BigInteger.TWO.pow(63);
	static final BigInteger MAX_64 = DOIS_63.subtract(BigInteger.ONE);

	static String ctl(int c) {
		return String.valueOf((char) c);
	}

	static Stream<String> novas() {
		return NOVAS.stream();
	}

	record Base(String nome, Map<String, Object> resto) {
	}

	static final List<Base> IDS_E_EXECUTOR = List.of(new Base("central_lancamento_editar", entrada("valor", "1")),
			new Base("central_lancamento_excluir", entrada()), new Base("central_pendencia_editar", entrada("prazo", "2026-11-28")),
			new Base("central_compra_comprar", entrada("valorPago", "1")));

	static Map<String, Object> comId(Map<String, Object> resto, Object id) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", id);
		m.putAll(resto);
		return m;
	}

	static List<Object> idsRuins() {
		return java.util.Arrays.asList(0, -1, "0", "-5", "12/../x", "12?x=1", "12 13", 1.5, true, false, null, List.of(), Map.of(),
				DOIS_63, DOIS_63.toString(), "١٢", "", "  ", Double.NaN, Double.POSITIVE_INFINITY, "1e3", "0x10");
	}

	static Stream<Arguments> idsRuinsPorFerramenta() {
		var l = new ArrayList<Arguments>();
		for (Base b : IDS_E_EXECUTOR) {
			for (Object id : idsRuins()) {
				l.add(Arguments.of(b.nome(), b.resto(), id));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_1_2_3_5_id_ruim_nunca_chega_ao_caminho
	@ParameterizedTest
	@MethodSource("idsRuinsPorFerramenta")
	void ca11c_9_id_ruim_nunca_chega_ao_caminho(String nome, Map<String, Object> resto, Object id) {
		recusaLocal(nome, comId(resto, id));
	}

	static Stream<Arguments> idsPorFerramenta() {
		return IDS_E_EXECUTOR.stream().map(b -> Arguments.of(b.nome(), b.resto()));
	}

	// port: test_qa_spec47.py::test_ca47_1_2_3_5_id_maximo_de_64_bits_passa_e_o_caminho_so_tem_digitos
	@ParameterizedTest
	@MethodSource("idsPorFerramenta")
	void ca11c_9_id_maximo_de_64_bits_passa_e_o_caminho_so_tem_digitos(String nome, Map<String, Object> resto) throws Exception {
		responderEscrita("ok");
		rodar(nome, comId(resto, MAX_64));
		assertThat(unicoPedido().caminho()).contains(MAX_64.toString()).matches("[/a-z0-9-]+");
	}

	// port: test_qa_spec47.py::test_ca47_1_id_float_inteiro_e_texto_com_espacos_viram_inteiro
	@Test
	void ca11c_9_id_float_inteiro_e_texto_com_espacos_viram_inteiro() throws Exception {
		responderEscrita("ok");
		rodar("central_lancamento_excluir", "id", 12.0);
		rodarComId("OUTRA", "central_lancamento_excluir", "id", " 12 ");
		assertThat(central.pedidos().stream().map(p -> p.caminho()).toList()).containsExactly(LANCAMENTO, LANCAMENTO);
	}

	// --- limpar ---

	static Stream<Arguments> limparMalformado() {
		var l = new ArrayList<Arguments>();
		var bases = List.of(Arguments.of("central_lancamento_editar", entrada("id", 12, "valor", "1")),
				Arguments.of("central_pendencia_editar", entrada("id", 7, "prazo", "2026-11-28")));
		var limpares = new LinkedHashMap<Object, String>();
		limpares.put(Map.of("obs", 1), "limpar inválido");
		limpares.put(5, "limpar inválido");
		limpares.put(true, "limpar inválido");
		limpares.put(java.util.Arrays.asList((Object) null), "limpar inválido");
		limpares.put(List.of(List.of("obs")), "limpar inválido");
		limpares.put(List.of(Map.of("a", 1)), "limpar inválido");
		for (String v : List.of("valor", "id", "OBS", "__proto__", "limpar")) {
			limpares.put(List.of(v), "só ");
		}
		for (var b : bases) {
			limpares.forEach((lim, trecho) -> l.add(Arguments.of(b.get()[0], b.get()[1], lim, trecho)));
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_1_3_limpar_malformado_ou_fora_do_enum
	@ParameterizedTest
	@MethodSource("limparMalformado")
	@SuppressWarnings("unchecked")
	void ca11c_9_limpar_malformado_ou_fora_do_enum(String nome, Map<String, Object> base, Object limpar, String trecho) {
		var args = new LinkedHashMap<>(base);
		args.put("limpar", limpar);
		recusaLocal(nome, trecho, args);
	}

	// port: test_qa_spec47.py::test_ca47_1_limpar_nome_repetido_e_com_espacos_vira_um_null_so
	@Test
	void ca11c_9_limpar_nome_repetido_e_com_espacos_vira_um_null_so() throws Exception {
		responderEscrita("ok");
		rodar("central_lancamento_editar", "id", 12, "limpar", List.of(" obs ", "obs", "", "  "));
		assertThat(unicoPedido().texto()).isEqualTo(j("{'obs':null}"));
	}

	// port: test_qa_spec47.py::test_ca47_1_limpar_so_com_brancos_conta_como_nada_a_alterar
	@Test
	void ca11c_9_limpar_so_com_brancos_conta_como_nada_a_alterar() {
		recusaLocal("central_lancamento_editar", "Nada a alterar", entrada("id", 12, "limpar", List.of("", " ")));
	}

	// port: test_qa_spec47.py::test_ca47_3_campo_em_limpar_e_com_valor_ao_mesmo_tempo
	@ParameterizedTest
	@ValueSource(strings = { "prazo:2026-11-28", "observacao:x", "lembrarEm:2026-12-01T08:00" })
	void ca11c_9_campo_em_limpar_e_com_valor_ao_mesmo_tempo(String par) {
		String campo = par.substring(0, par.indexOf(':'));
		String valor = par.substring(par.indexOf(':') + 1);
		recusaLocal("central_pendencia_editar", "em limpar e também com valor", entrada("id", 7, "limpar", List.of(campo), campo, valor));
	}

	// port: test_qa_spec47.py::test_ca47_3_limpar_com_valor_em_branco_do_mesmo_campo_e_aceito
	@Test
	void ca11c_9_limpar_com_valor_em_branco_do_mesmo_campo_e_aceito() throws Exception {
		responderEscrita("ok");
		rodar("central_pendencia_editar", "id", 7, "limpar", List.of("prazo"), "prazo", "  ");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'prazo':null}"));
	}

	// port: test_qa_spec47.py::test_ca47_3_limpar_tudo_de_uma_vez
	@Test
	void ca11c_9_limpar_tudo_de_uma_vez() throws Exception {
		responderEscrita("ok");
		rodar("central_pendencia_editar", "id", 7, "limpar", List.of("observacao", "prazo", "lembrarEm"), "prioridade", "alta");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'prioridade':'ALTA','observacao':null,'prazo':null,'lembrarEm':null}"));
	}

	// port: test_qa_spec47.py::test_ca47_1_limpar_nao_pode_ser_campo_de_outra_ferramenta
	@Test
	void ca11c_9_limpar_nao_pode_ser_campo_de_outra_ferramenta() {
		recusaLocal("central_lancamento_editar", "só obs, formaPagamento", entrada("id", 12, "limpar", List.of("prazo")));
		recusaLocal("central_pendencia_editar", "só observacao, prazo, lembrarEm", entrada("id", 7, "limpar", List.of("obs")));
	}

	// port: test_qa_spec47.py::test_ca47_1_categoria_e_conta_juntas_recusadas_e_uma_em_branco_nao_conta
	@Test
	void ca11c_11_categoria_e_conta_juntas_recusadas_e_uma_em_branco_nao_conta() throws Exception {
		recusaLocal("central_lancamento_editar", entrada("id", 12, "categoria", "A", "conta", "B"));
		responderEscrita("ok");
		rodar("central_lancamento_editar", "id", 12, "categoria", "Lazer", "conta", "  ");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'categoria':'Lazer'}"));
	}

	static Stream<Arguments> semNenhumCampo() {
		return Stream.of(Arguments.of("central_lancamento_editar", entrada("id", 12)), Arguments.of("central_pendencia_editar", entrada("id", 7)),
				Arguments.of("central_conta_criar", entrada("nome", " ", "valor", " ", "categoria", "")));
	}

	// port: test_qa_spec47.py::test_ca47_1_3_4_sem_nenhum_campo_nao_chama
	@ParameterizedTest
	@MethodSource("semNenhumCampo")
	void ca11c_11_sem_nenhum_campo_nao_chama(String nome, Map<String, Object> args) {
		recusaLocal(nome, args);
	}

	// --- valores ---

	static Stream<Arguments> valores() {
		return Stream.of(Arguments.of("2.300", "2300"), Arguments.of("0.300", "0.3"), Arguments.of("1.234.567", "1234567"),
				Arguments.of("152,30", "152.3"), Arguments.of(" R$ 1.234,56 ", "1234.56"), Arguments.of(2300, "2300"),
				Arguments.of(2.3, "2.3"), Arguments.of("0,01", "0.01"), Arguments.of("00045,90", "45.9"));
	}

	static final List<Object[]> CAMPOS_VALOR = List.of(new Object[] { "central_lancamento_editar", "valor", entrada("id", 12) },
			new Object[] { "central_compra_comprar", "valorPago", entrada("id", 3) },
			new Object[] { "central_conta_criar", "valor", entrada("nome", "N", "categoria", "C") });

	@SuppressWarnings("unchecked")
	static Map<String, Object> comCampo(Object[] c, Object valor) {
		var m = new LinkedHashMap<>((Map<String, Object>) c[2]);
		m.put((String) c[1], valor);
		return m;
	}

	static Stream<Arguments> valoresPorCampo() {
		var l = new ArrayList<Arguments>();
		valores().forEach(a -> {
			for (Object[] c : CAMPOS_VALOR) {
				l.add(Arguments.of(c[0], comCampo(c, a.get()[0]), c[1], a.get()[1]));
			}
		});
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_valores_validos_normalizados
	@ParameterizedTest
	@MethodSource("valoresPorCampo")
	void ca11c_9_valores_validos_normalizados(String nome, Map<String, Object> args, String campo, String esperado) throws Exception {
		responderEscrita("ok");
		rodar(nome, args);
		assertThat(corpo(unicoPedido()).get(campo).asString()).isEqualTo(esperado);
	}

	static List<Object> valoresRuins() {
		return List.of("12.34.56", "0", "0,00", "-5", "-0.01", 0, -3, 0.0, -2.5, true, false, "abc", "1e3", "1,234", "∞", Double.NaN,
				Double.POSITIVE_INFINITY, List.of(), Map.of(), "12,3,4");
	}

	static Stream<Arguments> valoresRuinsPorCampo() {
		var l = new ArrayList<Arguments>();
		for (Object ruim : valoresRuins()) {
			for (Object[] c : CAMPOS_VALOR) {
				l.add(Arguments.of(c[0], comCampo(c, ruim)));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_valores_invalidos_recusados_sem_chamar
	@ParameterizedTest
	@MethodSource("valoresRuinsPorCampo")
	void ca11c_9_valores_invalidos_recusados_sem_chamar(String nome, Map<String, Object> args) {
		var e = recusaLocal(nome, args);
		assertThat(e.getMessage()).doesNotContain("DESPESA").doesNotContain("RECEITA");
	}

	// port: test_qa_spec47.py::test_ca47_5_valor_pago_ausente
	@Test
	void ca11c_11_valor_pago_ausente() {
		recusaLocal("central_compra_comprar", "valor pago", entrada("id", 3));
	}

	// port: test_qa_spec47.py::test_ca47_valor_enorme_nao_perde_precisao
	@Test
	void ca11c_9_valor_enorme_nao_perde_precisao() throws Exception {
		responderEscrita("ok");
		rodar("central_lancamento_editar", "id", 12, "valor", "123456789012345678901234567890.12");
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo("123456789012345678901234567890.12");
	}

	// --- textos ---

	record Limite(String nome, String campo, int limite, Map<String, Object> base, boolean multi) {
	}

	static final List<Limite> LIMITES = List.of(new Limite("central_lancamento_editar", "descricao", 200, entrada("id", 12), false),
			new Limite("central_lancamento_editar", "obs", 1000, entrada("id", 12), true),
			new Limite("central_lancamento_editar", "formaPagamento", 100, entrada("id", 12), false),
			new Limite("central_lancamento_editar", "categoria", 100, entrada("id", 12), false),
			new Limite("central_pendencia_editar", "titulo", 200, entrada("id", 7), false),
			new Limite("central_pendencia_editar", "observacao", 1000, entrada("id", 7), true),
			new Limite("central_conta_criar", "nome", 100, entrada("valor", "1", "categoria", "C"), false),
			new Limite("central_conta_criar", "categoria", 80, entrada("nome", "N", "valor", "1"), false),
			new Limite("central_compra_comprar", "loja", 80, entrada("id", 3, "valorPago", "1"), false),
			new Limite("central_compra_comprar", "obs", 1000, entrada("id", 3, "valorPago", "1"), true));

	static Stream<Limite> limites() {
		return LIMITES.stream();
	}

	static Map<String, Object> com(Limite l, Object valor) {
		var m = new LinkedHashMap<>(l.base());
		m.put(l.campo(), valor);
		return m;
	}

	// port: test_qa_spec47.py::test_d5b_limite_exato_passa_e_um_a_mais_recusa
	@ParameterizedTest
	@MethodSource("limites")
	void ca11c_9_limite_exato_passa_e_um_a_mais_recusa(Limite l) throws Exception {
		responderEscrita("ok");
		rodar(l.nome(), com(l, "a".repeat(l.limite())));
		assertThat(corpo(unicoPedido()).get(l.campo()).asString()).hasSize(l.limite());
		central.zerar();
		recusaLocal(l.nome(), com(l, "a".repeat(l.limite() + 1)));
	}

	// port: test_qa_spec47.py::test_d5b_emoji_perto_do_limite_utf16
	@ParameterizedTest
	@MethodSource("limites")
	void ca11c_9_emoji_perto_do_limite_utf16(Limite l) throws Exception {
		responderEscrita("ok");
		recusaLocal(l.nome(), com(l, "a".repeat(l.limite() - 1) + "😀"));
		rodar(l.nome(), com(l, "a".repeat(l.limite() - 2) + "😀"));
		central.zerar();
		recusaLocal(l.nome(), com(l, "😀".repeat(l.limite() / 2 + 1)));
	}

	static List<String> ruins() {
		return List.of("a\ud800b", "\udfff", "a" + ctl(0) + "b", "a" + ctl(7) + "b", "a" + ctl(0x1b) + "b", "a" + ctl(0x7f) + "b",
				"a" + ctl(0x85) + "b", "a" + ctl(0x0b) + "b", "a" + ctl(0x0c) + "b");
	}

	static Stream<Arguments> limitesERuins() {
		var l = new ArrayList<Arguments>();
		for (Limite lim : LIMITES) {
			for (String ruim : ruins()) {
				l.add(Arguments.of(lim, ruim));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_d5b_surrogate_e_controle_recusados
	@ParameterizedTest
	@MethodSource("limitesERuins")
	void ca11c_9_surrogate_e_controle_recusados(Limite l, String ruim) {
		recusaLocal(l.nome(), com(l, ruim));
	}

	// port: test_qa_spec47.py::test_d5b_quebra_de_linha_so_em_obs_e_observacao
	@ParameterizedTest
	@MethodSource("limites")
	void ca11c_9_quebra_de_linha_so_em_obs_e_observacao(Limite l) throws Exception {
		responderEscrita("ok");
		for (String quebra : List.of("a\nb", "a\r\nb", "a\rb")) {
			if (l.multi()) {
				rodar(l.nome(), com(l, quebra));
			}
			else {
				recusaLocal(l.nome(), com(l, quebra));
			}
		}
	}

	// port: test_qa_spec47.py::test_d5b_texto_com_tipo_errado_nao_vira_string
	@Test
	void ca11c_9_texto_com_tipo_errado_nao_vira_string() {
		recusaLocal("central_lancamento_editar", entrada("id", 12, "descricao", 123));
		recusaLocal("central_lancamento_editar", entrada("id", 12, "descricao", List.of("a")));
		recusaLocal("central_lancamento_editar", entrada("id", 12, "obs", Map.of("a", 1)));
		recusaLocal("central_pendencia_editar", entrada("id", 7, "titulo", 5));
		recusaLocal("central_pendencia_editar", entrada("id", 7, "observacao", 5));
		recusaLocal("central_compra_comprar", entrada("id", 3, "valorPago", "1", "loja", 5));
	}

	// port: test_qa_spec47.py::test_d5b_unicode_comum_e_preservado
	@Test
	void ca11c_9_unicode_comum_e_preservado() throws Exception {
		responderEscrita("ok");
		rodar("central_lancamento_editar", "id", 12, "descricao", "Pão de açúcar – 日本語 😀", "obs", "ação\nsegunda linha");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'descricao':'Pão de açúcar – 日本語 😀','obs':'ação\\nsegunda linha'}"));
	}

	// port: test_qa_spec47.py::test_d5b_titulo_so_com_espacos_nao_e_campo_informado
	@Test
	void ca11c_9_titulo_so_com_espacos_nao_e_campo_informado() {
		recusaLocal("central_pendencia_editar", "Nada a alterar", entrada("id", 7, "titulo", "   "));
	}

	// --- pendência: prazo, prioridade, lembrete ---

	static Stream<Object> prazosInvalidos() {
		return Stream.of("2026-02-30", "2026-13-01", "28/11/2026", "2026-1-5", 20261128, true, "ontem", "2026-11-28T10:00",
				"２０２６-１１-２８");
	}

	// port: test_qa_spec47.py::test_ca47_3_prazo_invalido
	@ParameterizedTest
	@MethodSource("prazosInvalidos")
	void ca11c_11_prazo_invalido(Object prazo) {
		recusaLocal("central_pendencia_editar", entrada("id", 7, "prazo", prazo));
	}

	// port: test_qa_spec47.py::test_ca47_3_prioridade_invalida
	@ParameterizedTest
	@MethodSource("prioridadesInvalidas")
	void ca11c_11_prioridade_invalida(Object prio) {
		recusaLocal("central_pendencia_editar", entrada("id", 7, "prioridade", prio));
	}

	static Stream<Object> prioridadesInvalidas() {
		return Stream.of("URGENTE", "baixa", 1, true, "ALTA ou NORMAL");
	}

	// port: test_qa_spec47.py::test_ca47_3_prioridade_minuscula_e_normalizada
	@Test
	void ca11c_11_prioridade_minuscula_e_normalizada() throws Exception {
		responderEscrita("ok");
		rodar("central_pendencia_editar", "id", 7, "prioridade", " alta ");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'prioridade':'ALTA'}"));
	}

	// port: test_qa_spec47.py::test_ca47_3_lembrete_no_passado_pelo_relogio_recusado
	@ParameterizedTest
	@ValueSource(strings = { "2026-10-11T08:00", "2000-01-01T00:00", "2026-10-12T00:00:00-03:00", "2020-01-01T00:00:00Z",
			"2026-10-11T23:00:00+14:00" })
	void ca11c_11_lembrete_no_passado_pelo_relogio_recusado(String lembrar) {
		recusaLocal("central_pendencia_editar", entrada("id", 7, "lembrarEm", lembrar));
	}

	static Stream<Object> lembretesMalformados() {
		return Stream.of("amanhã", "2026-12-01", "2026-12-01T25:00", "2026-12-01T08:00+19:00", "2026-12-01T08:00:00-18:01", 20261201, true,
				"2026-12-01T08:00:00.1234567Z", "2026-12-01T08", "2026-12-01 08:00 -03");
	}

	// port: test_qa_spec47.py::test_ca47_3_lembrete_malformado
	@ParameterizedTest
	@MethodSource("lembretesMalformados")
	void ca11c_11_lembrete_malformado(Object lembrar) {
		recusaLocal("central_pendencia_editar", entrada("id", 7, "lembrarEm", lembrar));
	}

	// port: test_qa_spec47.py::test_ca47_3_lembrete_sem_fuso_vale_brasilia_e_outro_fuso_vai_como_veio
	@Test
	void ca11c_11_lembrete_sem_fuso_vale_brasilia_e_outro_fuso_vai_como_veio() throws Exception {
		responderEscrita("ok");
		rodar("central_pendencia_editar", "id", 7, "lembrarEm", "2026-12-01T08:00");
		rodarComId("B", "central_pendencia_editar", "id", 7, "lembrarEm", "2026-12-01 08:00:00+09:00");
		rodarComId("C", "central_pendencia_editar", "id", 7, "lembrarEm", "2026-12-01T08:00:00Z");
		assertThat(central.pedidos().stream().map(p -> corpo(p).get("lembrarEm").asString()).toList())
			.containsExactly("2026-12-01T08:00:00-03:00", "2026-12-01T08:00:00+09:00", "2026-12-01T08:00:00Z");
	}

	// --- conta criar ---

	static Stream<Arguments> opcionaisDaConta() {
		return Stream.of(Arguments.of("diaVencimento", 0), Arguments.of("diaVencimento", 32), Arguments.of("diaVencimento", -1),
				Arguments.of("diaVencimento", "abc"), Arguments.of("diaVencimento", true), Arguments.of("diaVencimento", 15.5),
				Arguments.of("diaVencimento", 1L << 40), Arguments.of("aPartirDe", "2026-13"), Arguments.of("aPartirDe", "2026-1"),
				Arguments.of("aPartirDe", "2026-10-01"), Arguments.of("aPartirDe", 202610), Arguments.of("ateMes", "dezembro"),
				Arguments.of("ateMes", "2026-00"), Arguments.of("recorrente", "true"), Arguments.of("recorrente", "sim"),
				Arguments.of("recorrente", 1), Arguments.of("recorrente", 0), Arguments.of("recorrente", ""),
				Arguments.of("recorrente", "false"), Arguments.of("recorrente", List.of()));
	}

	// port: test_qa_spec47.py::test_ca47_4_opcional_invalido
	@ParameterizedTest
	@MethodSource("opcionaisDaConta")
	void ca11c_11_opcional_invalido_da_conta(String campo, Object valor) {
		recusaLocal("central_conta_criar", entrada("nome", "Internet", "valor", "119,90", "categoria", "Moradia", campo, valor));
	}

	// port: test_qa_spec47.py::test_ca47_4_ate_mes_antes_de_a_partir_de
	@Test
	void ca11c_11_ate_mes_antes_de_a_partir_de() {
		var e = recusaLocal("central_conta_criar", entrada("nome", "I", "valor", "1", "categoria", "C", "aPartirDe", "2026-12", "ateMes", "2026-11"));
		assertThat(e.getMessage()).contains("ateMes");
		// sem aPartirDe, o mes atual (2026-10) e o piso
		recusaLocal("central_conta_criar", entrada("nome", "I", "valor", "1", "categoria", "C", "ateMes", "2026-09"));
	}

	// port: test_qa_spec47.py::test_ca47_4_ate_mes_igual_passa_e_recorrente_false_vai
	@Test
	void ca11c_11_ate_mes_igual_passa_e_recorrente_false_vai() throws Exception {
		responderEscrita("ok");
		rodar("central_conta_criar", "nome", "I", "valor", "1", "categoria", "C", "aPartirDe", "2026-12", "ateMes", "2026-12", "recorrente", false,
				"diaVencimento", "31");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'nome':'I','valor':'1','categoria':'C','diaVencimento':31,'aPartirDe':'2026-12',"
				+ "'recorrente':false,'ateMes':'2026-12'}"));
	}

	// port: test_qa_spec47.py::test_ca47_4_obrigatorio_ausente
	@ParameterizedTest
	@ValueSource(strings = { "nome", "valor", "categoria" })
	void ca11c_11_obrigatorio_ausente(String faltando) {
		var args = entrada("nome", "I", "valor", "1", "categoria", "C");
		args.remove(faltando);
		recusaLocal("central_conta_criar", args);
	}

	// port: test_qa_spec47.py::test_ca47_4_campo_desconhecido_recusado
	@Test
	void ca11c_11_campo_desconhecido_recusado_na_conta() {
		recusaLocal("central_conta_criar", entrada("nome", "I", "valor", "1", "categoria", "C", "id", 5));
		recusaLocal("central_conta_criar", entrada("nome", "I", "valor", "1", "categoria", "C", "limpar", List.of("obs")));
	}

	// --- compra ---

	static Stream<Arguments> opcionaisDaCompra() {
		return Stream.of(Arguments.of("dataCompra", "2026-02-30"), Arguments.of("dataCompra", "hoje"), Arguments.of("dataCompra", 20261001),
				Arguments.of("geraLancamento", "sim"), Arguments.of("geraLancamento", "true"), Arguments.of("geraLancamento", 1),
				Arguments.of("geraLancamento", 0), Arguments.of("geraLancamento", ""), Arguments.of("geraLancamento", List.of()));
	}

	// port: test_qa_spec47.py::test_ca47_5_opcional_invalido
	@ParameterizedTest
	@MethodSource("opcionaisDaCompra")
	void ca11c_11_opcional_invalido_da_compra(String campo, Object valor) {
		recusaLocal("central_compra_comprar", entrada("id", 3, "valorPago", "1", campo, valor));
	}

	// port: test_qa_spec47.py::test_ca47_5_gera_lancamento_false_vai_no_corpo
	@Test
	void ca11c_11_gera_lancamento_false_vai_no_corpo() throws Exception {
		responderEscrita("ok");
		rodar("central_compra_comprar", "id", 3, "valorPago", "1", "geraLancamento", false);
		assertThat(corpo(unicoPedido()).get("geraLancamento").asBoolean(true)).isFalse();
		assertThat(unicoPedido().texto()).contains("\"geraLancamento\":false");
	}

	// port: test_qa_spec47.py::test_ca47_5_campos_que_nao_existem
	@Test
	void ca11c_11_campos_que_nao_existem_na_compra() {
		recusaLocal("central_compra_comprar", entrada("id", 3, "valorPago", "1", "limpar", List.of("obs")));
		recusaLocal("central_compra_comprar", entrada("id", 3, "valorPago", "1", "valor", "1"));
	}

	// --- DELETE ---

	// port: test_qa_spec47.py::test_ca47_2_delete_sem_corpo_nem_content_type
	@Test
	void ca11c_5_delete_sem_corpo_nem_content_type() throws Exception {
		responderEscrita("Excluído: Despesa R$ 152,30 em Mercado, 12/11");
		String r = rodar("central_lancamento_excluir", "id", 12);
		var req = unicoPedido();
		assertThat(req.metodo()).isEqualTo("DELETE");
		assertThat(req.corpo()).isEmpty();
		assertThat(req.temHeader("content-type")).isFalse();
		assertThat(req.temHeader("content-length")).isFalse();
		assertThat(r).contains("Excluído: Despesa").contains("Chave (para central_desfazer)");
	}

	// --- idempotência e concorrência ---

	// port: test_qa_spec47.py::test_ca47_7_retentativa_de_delete_apos_timeout_reusa_chave
	@Test
	void ca11c_5_retentativa_de_delete_apos_timeout_reusa_chave() {
		timeoutNaPrimeira("ok");
		String m = mid("MD");
		var c = chamada("central_lancamento_excluir", entrada("id", 12));
		rodarPelaConversa(DONO, m, c, c);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_qa_spec47.py::test_ca47_7_patch_e_delete_ok_no_mesmo_turno_chaves_diferentes
	@Test
	void ca11c_5_patch_e_delete_ok_no_mesmo_turno_chaves_diferentes() {
		responderEscrita("ok");
		String m = mid("MX");
		rodarPelaConversa(DONO, m, chamada("central_lancamento_editar", entrada("id", 12, "valor", "1")),
				chamada("central_lancamento_excluir", entrada("id", 12)));
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_qa_spec47.py::test_ca47_7_ids_diferentes_apos_timeout_nao_dividem_chave
	@Test
	void ca11c_17_ids_diferentes_apos_timeout_nao_dividem_chave() {
		responderSempre(Resp.silencio());
		String m = mid("MY");
		var saidas = emTurno(m, () -> exec("central_lancamento_excluir", entrada("id", 12)),
				() -> exec("central_lancamento_excluir", entrada("id", 13)));
		saidas.forEach(s -> assertThat(ehIncerto((Exception) s)).isTrue());
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_qa_spec47.py::test_ca47_7_mesmo_patch_com_corpo_diferente_apos_timeout_usa_chave_nova
	@Test
	void ca11c_17_mesmo_patch_com_corpo_diferente_apos_timeout_usa_chave_nova() {
		responderSempre(Resp.silencio());
		String m = mid("MZ");
		var saidas = emTurno(m, () -> exec("central_lancamento_editar", entrada("id", 12, "valor", "1")),
				() -> exec("central_lancamento_editar", entrada("id", 12, "valor", "2")));
		saidas.forEach(s -> assertThat(ehIncerto((Exception) s)).isTrue());
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_qa_spec47.py::test_ca47_7_429_mantem_a_chave_na_retentativa
	@Test
	void ca11c_17_429_mantem_a_chave_na_retentativa() {
		var n = new AtomicInteger();
		central.regra(p -> n.incrementAndGet() == 1 ? Resp.json(429, mapa("erro", "limite_excedido", "mensagem", "Calma.")) : escrita(p, "ok"));
		String m = mid("M429");
		var saidas = emTurno(m, () -> exec("central_lancamento_excluir", entrada("id", 12)),
				() -> exec("central_lancamento_excluir", entrada("id", 12)));
		assertThat(((Exception) saidas.get(0)).getMessage()).contains("Calma.").contains("de novo");
		assertThat(saidas.get(1)).isInstanceOf(String.class);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_qa_spec47.py::test_ca47_7_duas_conversas_ao_mesmo_tempo_nao_misturam_chaves (threads reais, com latch)
	@Test
	void ca11c_17_duas_conversas_ao_mesmo_tempo_nao_misturam_chaves() throws Exception {
		responderEscrita("ok");
		convDoDono();
		paralelo(turnoEm("A", "central_lancamento_excluir", entrada("id", 1)), turnoEm("B", "central_lancamento_excluir", entrada("id", 2)));
		assertThat(central.chaves().stream().sorted().toList()).containsExactly("A:1", "B:1");
	}

	// --- respostas da Central ---

	// port: test_qa_spec47.py::test_ca47_6_nada_mudou_com_200_nao_diz_que_gravou
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_8_nada_mudou_com_200_nao_diz_que_gravou(String nome) throws Exception {
		responderJson(200, mapa("descricao", "Nada mudou: igual.", "chave", "K"));
		String r = rodar(nome, args(nome));
		assertThat(r).isEqualTo("Nada mudou: igual.").doesNotContain("Feito").doesNotContain("desfazer");
	}

	// port: test_qa_spec47.py::test_ca47_7_nada_mudou_com_replay_volta_como_nada_mudou
	@Test
	void ca11c_8_nada_mudou_com_replay_volta_como_nada_mudou() throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "Nada mudou: igual.")).com("Idempotent-Replay", "true"));
		assertThat(rodar("central_lancamento_editar", "id", 12, "valor", "1")).isEqualTo("Nada mudou: igual.");
	}

	// port: test_qa_spec47.py::test_ca47_6_nada_mudou_com_espaco_antes_nao_diz_que_gravou
	@Test
	void ca11c_8_nada_mudou_com_espaco_antes_nao_diz_que_gravou() throws Exception {
		responderJson(200, mapa("descricao", "  Nada mudou: igual.", "chave", "K"));
		assertThat(rodar("central_lancamento_editar", "id", 12, "valor", "1")).doesNotContain("Feito na Central");
	}

	static Stream<Object> corposEstranhos() {
		return Stream.of(mapa(), mapa("descricao", null), mapa("descricao", 5), mapa("descricao", List.of("a")), mapa("chave", 7),
				mapa("id", "x"), mapa("id", true));
	}

	// port: test_qa_spec47.py::test_ca47_6_resposta_200_estranha_nao_lanca_excecao_inesperada
	@ParameterizedTest
	@MethodSource("corposEstranhos")
	void ca11c_8_resposta_200_estranha_nao_lanca_excecao_inesperada(Object corpoResp) throws Exception {
		responderJson(200, corpoResp);
		for (String nome : NOVAS) {
			String r = rodarComId("E" + nome + mid(""), nome, args(nome));
			assertThat(r).isNotBlank();
		}
	}

	// port: test_qa_spec47.py::test_ca47_6_200_com_json_que_nao_e_objeto_e_incerto
	@ParameterizedTest
	@ValueSource(strings = { "[]", "\"texto\"", "5", "null", "[1,2]" })
	void ca11c_18_200_com_json_que_nao_e_objeto_e_incerto(String json) {
		responderSempre(Resp.json(200, json));
		assertThat(ehIncerto(recusa("central_lancamento_excluir", "id", 12))).isTrue();
	}

	static Stream<Object> originaisEstranhos() {
		return Stream.of(null, "x", List.of(), 5, mapa());
	}

	// port: test_qa_spec47.py::test_ca47_7_chave_reutilizada_com_original_estranho
	@ParameterizedTest
	@MethodSource("originaisEstranhos")
	void ca11c_8_chave_reutilizada_com_original_estranho(Object original) throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "mensagem", "m", "original", original));
		String r = rodar("central_lancamento_excluir", "id", 12);
		assertThat(r).startsWith("Já estava feito").contains("Não repita");
	}

	// port: test_qa_spec47.py::test_ca47_6_409_de_outro_tipo_e_erro_normal
	@Test
	void ca11c_8_409_de_outro_tipo_e_erro_normal() {
		responderJson(409, mapa("erro", "conflito", "mensagem", "Conflito."));
		assertThat(recusa("central_lancamento_excluir", "id", 12).getMessage()).contains("Conflito.");
	}

	record Erro4xx(int status, String erro, String msg, String extra) {
	}

	static Stream<Arguments> erros4xx() {
		var lista = List.of(new Erro4xx(422, "lancamento_gerado", "Gerado pela Central.", "não se edita nem se exclui"),
				new Erro4xx(422, "conta_existente", "Já existe Internet.", "central_conta_ajustar"),
				new Erro4xx(422, "regra_negocio", "Mês fechado.", "RN-45"), new Erro4xx(422, "item_ja_comprado", "Já comprado.", ""),
				new Erro4xx(422, "lista_sem_categoria", "Lista sem categoria.", ""), new Erro4xx(404, "nao_encontrado", "Não achei.", ""),
				new Erro4xx(400, "dados_invalidos", "Campo ruim.", "valor"), new Erro4xx(429, "limite_excedido", "Muitas.", "de novo"),
				new Erro4xx(401, "token_invalido", "x", "CENTRAL_TOKEN"));
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS) {
			for (Erro4xx e : lista) {
				l.add(Arguments.of(nome, e));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_6_erros_4xx_trazem_a_mensagem
	@ParameterizedTest
	@MethodSource("erros4xx")
	void ca11c_7_erros_4xx_trazem_a_mensagem(String nome, Erro4xx e) {
		var corpoR = mapa("erro", e.erro(), "mensagem", e.msg());
		if (e.erro().equals("regra_negocio")) {
			corpoR.put("codigo", "RN-45");
		}
		if (e.erro().equals("dados_invalidos")) {
			corpoR.put("campo", "valor");
		}
		responderJson(e.status(), corpoR);
		var ex = recusa(nome, args(nome));
		assertThat(ehIncerto(ex)).isFalse();
		if (!e.erro().equals("token_invalido")) {
			assertThat(ex.getMessage()).contains(e.msg());
		}
		assertThat(ex.getMessage()).contains(e.extra());
	}

	static Stream<Arguments> cincoXxPorFerramenta() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS) {
			for (int status : List.of(500, 502, 503, 504)) {
				l.add(Arguments.of(nome, status));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_6_5xx_e_incerto_mesmo_sem_corpo_json
	@ParameterizedTest
	@MethodSource("cincoXxPorFerramenta")
	void ca11c_18_5xx_e_incerto_mesmo_sem_corpo_json(String nome, int status) {
		responderSempre(Resp.texto(status, "Bad Gateway"));
		var e = recusa(nome, args(nome));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).contains("não repita sem conferir");
	}

	// port: test_qa_spec47.py::test_ca47_6_redirect_nao_e_seguido
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_18_redirect_nao_e_seguido(String nome) {
		responderSempre(Resp.vazio(302).com("Location", "https://servico.exemplo.test/login"));
		var e = recusa(nome, args(nome));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage()).contains("redirecionamento");
		assertThat(central.pedidos()).hasSize(1);
	}

	// --- token ---

	static Stream<Arguments> tokenEOnde() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS) {
			for (String onde : List.of("mensagem", "descricao", "original", "campo")) {
				l.add(Arguments.of(nome, onde));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_6_token_ecoado_pela_central_nunca_volta
	@ParameterizedTest
	@MethodSource("tokenEOnde")
	void ca11c_19_token_ecoado_pela_central_nunca_volta(String nome, String onde) {
		String eco = "Authorization: Bearer " + TOKEN;
		switch (onde) {
			case "mensagem" -> responderJson(422, mapa("erro", "regra_negocio", "mensagem", eco, "codigo", "X"));
			case "campo" -> responderJson(422, mapa("erro", "dados_invalidos", "mensagem", "m", "campo", TOKEN));
			case "descricao" -> responderJson(200, mapa("descricao", eco, "chave", TOKEN));
			default -> responderJson(409, mapa("erro", "chave_reutilizada", "original", mapa("descricao", eco, "chave", TOKEN)));
		}
		String r;
		try {
			r = rodar(nome, args(nome));
		}
		catch (Exception e) {
			assertThat(ehErroCentral(e)).isTrue();
			r = e.getMessage();
		}
		assertThat(r).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 12));
	}

	// port: test_qa_spec47.py::test_ca47_6_token_nao_aparece_no_log
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_19_token_nao_aparece_no_log(String nome) throws Exception {
		responderEscrita("ok");
		rodar(nome, args(nome));
		assertThat(log.tudo()).doesNotContain(TOKEN);
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN);
	}

	// port: test_qa_spec47.py::test_ca47_6_valor_ou_id_com_o_token_nao_volta_na_recusa
	@Test
	void ca11c_19_valor_ou_id_com_o_token_nao_volta_na_recusa() {
		assertThat(recusaLocal("central_lancamento_editar", entrada("id", 12, "valor", "abc " + TOKEN)).getMessage()).doesNotContain(TOKEN);
		assertThat(recusaLocal("central_lancamento_editar", entrada("id", "x" + TOKEN)).getMessage()).doesNotContain(TOKEN);
	}

	// --- autorização ---

	static Stream<Arguments> nomesEOutrosJids() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS) {
			for (String jid : List.of("5500000000011@s.whatsapp.net", "120363000000000077@g.us", "")) {
				l.add(Arguments.of(nome, jid));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_8_conversa_que_nao_e_a_do_dono_e_recusada
	@ParameterizedTest
	@MethodSource("nomesEOutrosJids")
	void ca11c_4_conversa_que_nao_e_a_do_dono_e_recusada(String nome, String jid) {
		var e = recusaEm(jid, nome, args(nome));
		assertThat(ehErroCentral(e)).isTrue();
		semPedidos();
	}

	// port: test_qa_spec47.py::test_ca47_8_autorizacao_vem_antes_da_validacao_do_id
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_4_autorizacao_vem_antes_da_validacao_do_id(String nome) {
		var e = recusaEm("5500000000011@s.whatsapp.net", nome, entrada("id", "lixo"));
		assertThat(e.getMessage().toLowerCase()).doesNotContain("inválido");
	}

	// --- entradas hostis em todos os campos: só ErroCentral ---

	static final Map<String, List<String>> CAMPOS_DE = Map.of("central_lancamento_editar",
			List.of("valor", "data", "competencia", "categoria", "conta", "descricao", "obs", "formaPagamento", "limpar"),
			"central_lancamento_excluir", List.of(), "central_pendencia_editar",
			List.of("titulo", "observacao", "prazo", "prioridade", "lembrarEm", "limpar"), "central_conta_criar",
			List.of("nome", "valor", "categoria", "diaVencimento", "aPartirDe", "ateMes", "recorrente"), "central_compra_comprar",
			List.of("valorPago", "dataCompra", "loja", "obs", "geraLancamento"));

	static List<Object> lixos() {
		return java.util.Arrays.asList(null, 0, -1, "", " ", "💥", List.of(), Map.of(), true, 1e308, ctl(0), "\ud800", BigInteger.TWO.pow(200));
	}

	static Stream<Arguments> nomesELixo() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS) {
			for (Object lixo : lixos()) {
				l.add(Arguments.of(nome, lixo));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec47.py::test_ca47_6_lixo_em_todos_os_campos_so_gera_erro_central
	@ParameterizedTest
	@MethodSource("nomesELixo")
	void ca11c_9_lixo_em_todos_os_campos_so_gera_erro_central(String nome, Object lixo) throws Exception {
		responderEscrita("ok");
		for (String campo : CAMPOS_DE.get(nome)) {
			var a = new LinkedHashMap<>(args(nome));
			a.put(campo, lixo);
			try {
				rodar(nome, a);
			}
			catch (Exception e) {
				assertThat(ehErroCentral(e)).as(nome + "." + campo + " = " + lixo + ": " + e).isTrue();
			}
		}
		for (var p : central.pedidos()) {
			JsonNode j = p.corpo().length == 0 ? null : p.json();
			assertThat(p.corpo().length == 0 || j != null).isTrue();
		}
	}
}
