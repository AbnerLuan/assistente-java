package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CA09.8 / D8: o validador {@code nucleo/JsonDoJiter}, sobre BYTES, no formato do pydantic-core 2.46.5 (jiter). A tabela
 * {@code passe/jiter-casos.json} foi gerada pelo .venv do Python (campo {@code modelo}: a resposta do PasseIn sem o limite
 * de 4096 bytes). Cada caso que o Python recusa como {@code json_invalid} tem de lançar {@code JsonInvalido} com a mensagem
 * exata; os demais têm de ler sem lançar.
 *
 * <p>
 * Interface de produção esperada: {@code public final class JsonDoJiter} com
 * {@code public static Object ler(byte[] corpo)} (Map, List, String, BigInteger, Double, Boolean ou null) e a exceção
 * aninhada {@code public static final class JsonInvalido extends RuntimeException}, cuja {@code getMessage()} é
 * {@code "Invalid JSON: <erro> at line L column C"}.
 */
class JsonDoJiterTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	static List<JsonNode> casos() {
		try {
			var lista = new ArrayList<JsonNode>();
			JSON.readTree(new ClassPathResource("passe/jiter-casos.json").getInputStream()).forEach(lista::add);
			return lista;
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	static Stream<Arguments> tabela() {
		return casos().stream().map(c -> Arguments.of(c.get("nome").asString(), c));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("tabela")
	void ca09_8_cada_caso_da_tabela_lanca_a_mensagem_do_python_ou_le(String nome, JsonNode caso) {
		byte[] corpo = Base64.getDecoder().decode(caso.get("corpo").asString());
		JsonNode erro = caso.get("modelo").get("resposta").get("detail").get(0);
		if (caso.get("modelo").get("status").asInt() == 422 && erro.get("type").asString().equals("json_invalid")) {
			assertThatThrownBy(() -> JsonDoJiter.ler(corpo)).as(nome)
					.isInstanceOf(JsonDoJiter.JsonInvalido.class)
					.hasMessage(erro.get("msg").asString());
		}
		else {
			org.assertj.core.api.Assertions.assertThatCode(() -> JsonDoJiter.ler(corpo)).as(nome).doesNotThrowAnyException();
		}
	}

	@Test
	void ca09_8_a_tabela_cobre_todos_os_erros_da_d8() {
		var mensagens = new ArrayList<String>();
		for (JsonNode c : casos()) {
			// 401 (passe válido na forma, recusado pela conferência) traz detail em texto, sem lista de erros
			if (!c.get("modelo").get("resposta").get("detail").isArray()) {
				continue;
			}
			JsonNode d = c.get("modelo").get("resposta").get("detail").get(0);
			if (d.get("type").asString().equals("json_invalid")) {
				mensagens.add(d.get("msg").asString().replaceAll(" at line .*", ""));
			}
		}
		assertThat(mensagens).contains("Invalid JSON: EOF while parsing a value", "Invalid JSON: EOF while parsing an object",
				"Invalid JSON: EOF while parsing a list", "Invalid JSON: EOF while parsing a string",
				"Invalid JSON: expected value", "Invalid JSON: expected ident", "Invalid JSON: expected `:`",
				"Invalid JSON: expected `,` or `}`", "Invalid JSON: expected `,` or `]`",
				"Invalid JSON: key must be a string", "Invalid JSON: trailing comma", "Invalid JSON: trailing characters",
				"Invalid JSON: invalid number", "Invalid JSON: number out of range", "Invalid JSON: invalid escape",
				"Invalid JSON: unexpected end of hex escape", "Invalid JSON: lone leading surrogate in hex escape",
				"Invalid JSON: invalid unicode code point",
				"Invalid JSON: control character (\\u0000-\\u001F) found while parsing a string",
				"Invalid JSON: recursion limit exceeded");
	}

	// --- valores lidos ---

	private static Object ler(String texto) {
		return JsonDoJiter.ler(texto.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void ca09_8_chave_repetida_fica_com_a_ultima() {
		assertThat(((Map<?, ?>) ler("{\"passe\":\"a\",\"passe\":\"b\"}")).get("passe")).isEqualTo("b");
		assertThat(((Map<?, ?>) ler("{\"passe\":\"a\",\"passe\":1}")).get("passe")).isNotInstanceOf(String.class);
	}

	@Test
	void ca09_8_nan_infinity_e_1e400_sao_aceitos() {
		var m = (Map<?, ?>) ler("{\"a\":NaN,\"b\":Infinity,\"c\":-Infinity,\"d\":1e400}");
		assertThat(m).hasSize(4);
		assertThat(((Number) m.get("a")).doubleValue()).isNaN();
		assertThat(((Number) m.get("b")).doubleValue()).isEqualTo(Double.POSITIVE_INFINITY);
		assertThat(((Number) m.get("d")).doubleValue()).isEqualTo(Double.POSITIVE_INFINITY);
	}

	@Test
	void ca09_8_inteiro_de_4300_digitos_vale_e_de_4301_e_number_out_of_range() {
		assertThat(ler("[" + "9".repeat(4300) + "]")).isInstanceOf(List.class);
		assertThat(((List<?>) ler("[" + "9".repeat(4300) + "]")).get(0)).isEqualTo(new BigInteger("9".repeat(4300)));
		assertThatThrownBy(() -> ler("[" + "9".repeat(4301) + "]")).isInstanceOf(JsonDoJiter.JsonInvalido.class)
				.hasMessageStartingWith("Invalid JSON: number out of range at line 1 column");
	}

	@Test
	void ca09_8_a_coluna_conta_bytes_e_nao_caracteres() {
		// "ç" tem 2 bytes em UTF-8: o erro depois dele cai 1 coluna adiante do que a contagem em caracteres daria
		assertThatThrownBy(() -> ler("{\"ç\":x}")).isInstanceOf(JsonDoJiter.JsonInvalido.class)
				.hasMessage("Invalid JSON: expected value at line 1 column 7");
		assertThatThrownBy(() -> ler("\n\n{\"a\":x}")).hasMessage("Invalid JSON: expected value at line 3 column 6");
	}

	@Test
	void ca09_8_texto_com_unicode_e_emoji_e_lido() {
		assertThat(((Map<?, ?>) ler("{\"passe\":\"çãõ-مرحبا-😀\"}")).get("passe")).isEqualTo("çãõ-مرحبا-😀");
		assertThat(((Map<?, ?>) ler("{\"passe\":\"\\ud83d\\ude00\"}")).get("passe")).isEqualTo("😀");
	}

	@Test
	void ca09_8_corpo_nulo_ou_vazio_nunca_estoura_fora_do_erro_esperado() {
		assertThatThrownBy(() -> JsonDoJiter.ler(new byte[0])).isInstanceOf(JsonDoJiter.JsonInvalido.class)
				.hasMessage("Invalid JSON: EOF while parsing a value at line 1 column 0");
	}

	// --- fuzz ---

	private static Object aleatorio(Random r, int fundo) {
		int tipo = r.nextInt(fundo > 3 ? 5 : 7);
		return switch (tipo) {
			case 0 -> null;
			case 1 -> r.nextBoolean();
			case 2 -> r.nextInt(2_000_000) - 1_000_000;
			case 3, 4 -> {
				int n = r.nextInt(8);
				var sb = new StringBuilder();
				for (int i = 0; i < n; i++) {
					sb.appendCodePoint(switch (r.nextInt(5)) {
						case 0 -> 'a' + r.nextInt(26);
						case 1 -> 0xE0 + r.nextInt(0x20);
						case 2 -> 0x4E00 + r.nextInt(100);
						case 3 -> 0x1F600 + r.nextInt(50);
						default -> r.nextInt(0x20);
					});
				}
				yield sb.toString();
			}
			case 5 -> {
				var lista = new ArrayList<Object>();
				for (int i = r.nextInt(4); i > 0; i--) {
					lista.add(aleatorio(r, fundo + 1));
				}
				yield lista;
			}
			default -> {
				var mapa = new java.util.LinkedHashMap<String, Object>();
				for (int i = r.nextInt(4); i > 0; i--) {
					mapa.put("k" + r.nextInt(100), aleatorio(r, fundo + 1));
				}
				yield mapa;
			}
		};
	}

	@Test
	void ca09_8_fuzz_de_ida_e_volta_le_o_que_o_jackson_escreve() {
		var r = new Random(20261120);
		for (int i = 0; i < 3000; i++) {
			Object valor = aleatorio(r, 0);
			String json = JSON.writeValueAsString(valor);
			Object lido = JsonDoJiter.ler(json.getBytes(StandardCharsets.UTF_8));
			assertThat(JSON.writeValueAsString(lido)).as(json).isEqualTo(json);
		}
	}

	@Test
	void ca09_8_fuzz_de_mutacao_so_lanca_o_erro_esperado() {
		var r = new Random(4096);
		var sementes = List.of("{\"passe\":\"a.b.c\"}", "{\"passe\":\"ç\\u00e7\\ud83d\\ude00\",\"x\":[1,2.5,-3e2,null,true,{}]}",
				"[{\"a\":{\"b\":[[[]]]}}]", "{\"passe\":NaN}");
		for (int i = 0; i < 6000; i++) {
			byte[] corpo = sementes.get(r.nextInt(sementes.size())).getBytes(StandardCharsets.UTF_8).clone();
			int mutacoes = 1 + r.nextInt(4);
			for (int m = 0; m < mutacoes && corpo.length > 0; m++) {
				switch (r.nextInt(3)) {
					case 0 -> corpo[r.nextInt(corpo.length)] = (byte) r.nextInt(256);
					case 1 -> corpo = java.util.Arrays.copyOf(corpo, r.nextInt(corpo.length + 1));
					default -> {
						int pos = r.nextInt(corpo.length);
						var novo = new byte[corpo.length + 1];
						System.arraycopy(corpo, 0, novo, 0, pos);
						String alfabeto = "{}[]\",:\\ \n\u0000-+.eE0123456789tfnaulNI";
						novo[pos] = (byte) alfabeto.charAt(r.nextInt(alfabeto.length()));
						System.arraycopy(corpo, pos, novo, pos + 1, corpo.length - pos);
						corpo = novo;
					}
				}
			}
			byte[] alvo = corpo;
			try {
				JsonDoJiter.ler(alvo);
			}
			catch (JsonDoJiter.JsonInvalido erro) {
				assertThat(erro.getMessage()).matches("Invalid JSON: .+ at line [0-9]+ column [0-9]+");
			}
			catch (Throwable inesperado) {
				throw new AssertionError("lançou " + inesperado + " com " + new String(alvo, StandardCharsets.ISO_8859_1),
						inesperado);
			}
		}
	}

	@Test
	void ca09_8_aninhamento_enorme_nao_estoura_a_pilha() {
		byte[] fundo = ("[".repeat(100_000)).getBytes(StandardCharsets.US_ASCII);
		assertThatThrownBy(() -> JsonDoJiter.ler(fundo)).isInstanceOf(JsonDoJiter.JsonInvalido.class)
				.hasMessageStartingWith("Invalid JSON: recursion limit exceeded");
	}
}
