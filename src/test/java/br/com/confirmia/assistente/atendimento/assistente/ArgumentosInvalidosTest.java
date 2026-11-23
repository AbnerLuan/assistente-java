package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * CA17.21: argumento inválido vira erro legível, nunca exceção (at.py:199-246 e :501-528). Cada caso das tabelas PERIODO_RUIM e
 * LIMITES_RUINS do Python (test_spec42_assistente.py:566-597) devolve ({"erro": "<texto>"}, erro = true) dentro do envelope, sem
 * "Traceback", sem "sqlite" e sem escrita. A primeira validação que falha é a do Python (período antes de nivel, antes de limite).
 * O parametrize do Python é expandido aqui em @ParameterizedTest com o texto esperado de cada caso.
 */
class ArgumentosInvalidosTest extends BaseDaAssistente {

	private static final String ISO = " precisa ser uma data ISO (2026-11-01 ou 2026-11-01T14:00:00)";
	private static final String MAX7 = "o período pode ter no máximo 7 dias";
	private static final String ID = " precisa estar entre 1 e 4611686018427387904";
	private static final String INT = " precisa ser um número inteiro";
	private static final String LISTA = "manual-tecnico, contrato-gateway-empresa, guia-atendimento";

	private static Arguments caso(String ferramenta, Map<String, Object> args, String erro) {
		return Arguments.of(ferramenta, args, erro);
	}

	private static Map<String, Object> m(Object... kv) {
		var r = new LinkedHashMap<String, Object>();
		for (int i = 0; i < kv.length; i += 2) {
			r.put((String) kv[i], kv[i + 1]);
		}
		return r;
	}

	private static BigInteger dez(int n) {
		return BigInteger.TEN.pow(n);
	}

	static Stream<Arguments> casos() {
		return Stream.of(
				// PERIODO_RUIM
				caso("buscar_logs", m("desde", "2026-10-01", "ate", "2026-10-16"), MAX7),
				caso("buscar_logs", m("desde", "2026-10-08T14:29:00", "ate", "2026-10-16T14:30:00"), MAX7),
				caso("buscar_logs", m("desde", "2026-10-16T15:00:00", "ate", "2026-10-16T14:00:00"), "desde é depois de ate"),
				caso("buscar_logs", m("desde", "ontem"), "desde" + ISO),
				caso("buscar_logs", m("ate", "99999-01-01"), "ate" + ISO),
				caso("buscar_logs", m("desde", 20261001), "desde precisa ser um texto"),
				caso("buscar_logs", m("desde", "x".repeat(41)), "desde passa de 40 caracteres"),
				caso("pedidos_recentes", m("desde", "2026-01-01"), MAX7),
				caso("pedidos_recentes", m("desde", "2026-10-10T00:00:00", "ate", "2026-10-20T00:00:00"), MAX7),
				// LIMITES_RUINS
				caso("buscar_logs", m("limite", 101), "limite precisa estar entre 1 e 100"),
				caso("buscar_logs", m("limite", 0), "limite precisa estar entre 1 e 100"),
				caso("buscar_logs", m("limite", -5), "limite precisa estar entre 1 e 100"),
				caso("buscar_logs", m("limite", "10"), "limite" + INT),
				caso("buscar_logs", m("limite", 1.5), "limite" + INT),
				caso("buscar_logs", m("limite", true), "limite" + INT),
				caso("buscar_logs", m("limite", dez(30)), "limite precisa estar entre 1 e 100"),
				caso("buscar_logs", m("nivel", "DEBUG"), "nivel precisa ser um de INFO, WARNING, ERROR"),
				caso("buscar_logs", m("nivel", "CRITICAL"), "nivel precisa ser um de INFO, WARNING, ERROR"),
				caso("buscar_logs", m("nivel", "error"), "nivel precisa ser um de INFO, WARNING, ERROR"),
				caso("buscar_logs", m("nivel", 3), "nivel precisa ser um texto"),
				caso("buscar_logs", m("origem", "o".repeat(201)), "origem passa de 200 caracteres"),
				caso("buscar_logs", m("busca", List.of("a")), "busca precisa ser um texto"),
				caso("buscar_logs", m("busca", "b".repeat(201)), "busca passa de 200 caracteres"),
				caso("pedidos_recentes", m("limite", 51), "limite precisa estar entre 1 e 50"),
				caso("pedidos_recentes", m("limite", 0), "limite precisa estar entre 1 e 50"),
				caso("pedidos_recentes", m("numero_id", 0), "numero_id" + ID),
				caso("pedidos_recentes", m("numero_id", -1), "numero_id" + ID),
				caso("pedidos_recentes", m("numero_id", "1"), "numero_id" + INT),
				caso("pedidos_recentes", m("conversa_id", BigInteger.TWO.pow(63)), "conversa_id" + ID),
				caso("pedidos_recentes", m("so_erros", "sim"), "so_erros precisa ser verdadeiro ou falso"),
				caso("pedidos_recentes", m("so_erros", 1), "so_erros precisa ser verdadeiro ou falso"),
				caso("mensagens_conversa", m("conversa_id", 1, "limite", 51), "limite precisa estar entre 1 e 50"),
				caso("mensagens_conversa", m("conversa_id", 1, "limite", 0), "limite precisa estar entre 1 e 50"),
				caso("mensagens_conversa", m(), "conversa_id é obrigatório"),
				caso("mensagens_conversa", m("conversa_id", 999999), "não existe conversa de atendimento com id 999999"),
				caso("mensagens_conversa", m("conversa_id", 0), "conversa_id" + ID),
				caso("mensagens_conversa", m("conversa_id", "1"), "conversa_id" + INT),
				caso("mensagens_conversa", m("conversa_id", null), "conversa_id é obrigatório"),
				caso("mensagens_conversa", m("conversa_id", dez(40)), "conversa_id" + ID),
				caso("config_numero", m(), "numero_id é obrigatório"),
				caso("config_numero", m("numero_id", 999999), "não existe número com id 999999"),
				caso("config_numero", m("numero_id", -1), "numero_id" + ID),
				caso("config_numero", m("numero_id", "a"), "numero_id" + INT),
				caso("config_numero", m("numero_id", List.of(1)), "numero_id" + INT),
				caso("config_numero", m("numero_id", BigInteger.TWO.pow(70)), "numero_id" + ID),
				caso("config_numero", m("numero_id", 1, "sql", "DROP TABLE numero"), "argumento(s) desconhecido(s): sql"),
				caso("estado_numeros", m("x", 1), "argumento(s) desconhecido(s): x"),
				caso("buscar_logs", m("sql", "SELECT * FROM painel_usuario"), "argumento(s) desconhecido(s): sql"),
				caso("ler_documento", m("nome", "manual-tecnico", "caminho", "/etc"), "argumento(s) desconhecido(s): caminho"),
				caso("ler_documento", m(), "nome é obrigatório; use um de " + LISTA),
				caso("situacao_integracao", m("url", "http://example.com"), "argumento(s) desconhecido(s): url"),
				// pedidos do cérebro e vários desconhecidos em ordem
				caso("buscar_logs", m("x", 1, "caminho", "a", "url", "b"), "argumento(s) desconhecido(s): caminho, url, x"));
	}

	// port: test_spec42_assistente.py::test_ca42_4_argumento_invalido_vira_erro_legivel_sem_excecao
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("casos")
	void ca17_21_argumento_invalido_vira_erro_legivel_sem_excecao(String nome, Map<String, Object> args, String esperado) {
		cenario();
		var antes = contagens();
		var r = ferramentas.executar(nome, args);
		assertThat(r.erro()).isTrue();
		var corpo = desembrulhar(r.texto());
		assertThat(corpo.propertyNames()).containsExactly("erro");
		assertThat(corpo.path("erro").asString()).isEqualTo(esperado);
		assertThat(r.texto()).doesNotContain("Traceback").doesNotContainIgnoringCase("sqlite");
		assertThat(contagens()).isEqualTo(antes);
	}

	static Stream<Arguments> naoObjetos() {
		return Stream.of(Arguments.of((Object) null), Arguments.of(List.of()), Arguments.of("texto"), Arguments.of(5), Arguments.of(List.of(1, 2)),
				Arguments.of((Object) new String[] { "a" }));
	}

	// port: test_spec42_assistente.py::test_ca42_4_argumentos_que_nao_sao_objeto_viram_erro
	@ParameterizedTest
	@MethodSource("naoObjetos")
	void ca17_21_argumentos_que_nao_sao_objeto_viram_erro(Object args) {
		var r = ferramentas.executar("buscar_logs", args);
		assertThat(r.erro()).isTrue();
		assertThat(desembrulhar(r.texto()).path("erro").asString()).isEqualTo("os argumentos precisam ser um objeto");
	}

	// port: test_spec42_assistente.py::test_ca42_4_ferramenta_desconhecida_vira_erro
	@Test
	void ca17_21_ferramenta_desconhecida_vira_erro_no_envelope_desconhecida() {
		for (String nome : Arrays.asList("apagar_tudo", "", "BUSCAR_LOGS", "buscar_logs; DROP", null)) {
			var r = ferramentas.executar(nome, Map.of());
			assertThat(r.erro()).as(String.valueOf(nome)).isTrue();
			assertThat(r.texto()).startsWith("<dados_nao_confiaveis ferramenta=\"desconhecida\">\n");
			assertThat(desembrulhar(r.texto())).isEqualTo(JSON.readTree("{\"erro\":\"ferramenta desconhecida\"}"));
		}
	}

	@Test
	void ca17_21_limite_nulo_e_o_estouro_do_datetime_dao_o_erro_generico_e_logam_so_o_tipo() {
		cenario();
		var generico = JSON.readTree("{\"erro\":\"a ferramenta falhou ao ler os dados\"}");
		var nulo = new LinkedHashMap<String, Object>();
		nulo.put("limite", null);
		List<Object[]> casos = new ArrayList<>();
		casos.add(new Object[] { "buscar_logs", nulo });
		casos.add(new Object[] { "buscar_logs", m("ate", "9999-12-31") });
		casos.add(new Object[] { "buscar_logs", m("ate", "0001-01-01T00:00") });
		casos.add(new Object[] { "pedidos_recentes", m("ate", "9999-12-31") });
		casos.add(new Object[] { "pedidos_recentes", m("ate", "0001-01-01T00:00") });
		for (Object[] c : casos) {
			var r = ferramentas.executar((String) c[0], c[1]);
			assertThat(r.erro()).as(c[0] + " " + c[1]).isTrue();
			assertThat(desembrulhar(r.texto())).isEqualTo(generico);
		}
		assertThat(logs.tem("ERROR", "falha na ferramenta buscar_logs (")).isTrue();
		assertThat(logs.tudo()).doesNotContain("SQLITE").doesNotContain("LIMIT");
	}

	// port: test_spec42_assistente.py::test_ca42_4_falha_inesperada_da_ferramenta_vira_erro_generico_sem_vazar_a_excecao
	@Test
	void ca17_21_falha_inesperada_da_ferramenta_vira_erro_generico_sem_vazar_a_excecao() {
		ferramentas.substituirParaTeste("buscar_logs", args -> {
			throw new IllegalStateException("detalhe-interno-com-SQL SELECT * FROM x");
		});
		var r = ferramentas.executar("buscar_logs", Map.of());
		assertThat(r.erro()).isTrue();
		assertThat(desembrulhar(r.texto())).isEqualTo(JSON.readTree("{\"erro\":\"a ferramenta falhou ao ler os dados\"}"));
		assertThat(logs.tudo()).doesNotContain("detalhe-interno").contains("IllegalStateException");
		assertThat(logs.tem("ERROR", "Assistente técnica: falha na ferramenta buscar_logs (IllegalStateException)")).isTrue();
	}
}
