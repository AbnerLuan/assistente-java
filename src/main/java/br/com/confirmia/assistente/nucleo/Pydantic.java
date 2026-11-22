package br.com.confirmia.assistente.nucleo;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As conversões do pydantic v2 (modo lax, como o FastAPI as usa) para validar corpo e caminho à mão, com os mesmos
 * `type`, `msg` e `ctx`. Cada auxiliar devolve o valor convertido ou, se inválido, registra o erro em {@link Erros}
 * e devolve null. `loc` é o caminho do campo, por exemplo {@code loc("body", "instancia")}.
 */
public final class Pydantic {

	// NaN, Infinity e -Infinity valem no JSON cru, como no json.loads do Python (o DecodificadorJson já conferiu o resto)
	private static final JsonMapper JSON = JsonMapper.builder()
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
		.build();
	private static final Pattern INTEIRO = Pattern.compile("[+-]?[0-9]+");
	private static final Set<String> VERDADEIROS = Set.of("1", "on", "t", "true", "y", "yes");
	private static final Set<String> FALSOS = Set.of("0", "off", "f", "false", "n", "no");

	private Pydantic() {
	}

	public static List<Object> loc(Object... partes) {
		return List.of(partes);
	}

	/** loc com mais um nível. */
	public static List<Object> loc(List<Object> base, Object nivel) {
		var nova = new ArrayList<>(base);
		nova.add(nivel);
		return nova;
	}

	// --- strip ---

	/** Espaço em branco como o `trim` do Rust do pydantic-core (propriedade White_Space do Unicode): tira U+00A0 e U+3000. */
	static boolean espaco(int c) {
		return (c >= 0x09 && c <= 0x0D) || c == 0x20 || c == 0x85 || c == 0xA0 || c == 0x1680
				|| (c >= 0x2000 && c <= 0x200A) || c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F
				|| c == 0x3000;
	}

	/** O strip_whitespace do pydantic. */
	public static String strip(String texto) {
		int inicio = 0;
		int fim = texto.length();
		while (inicio < fim && espaco(texto.charAt(inicio))) {
			inicio++;
		}
		while (fim > inicio && espaco(texto.charAt(fim - 1))) {
			fim--;
		}
		return texto.substring(inicio, fim);
	}

	// --- corpo ---

	/**
	 * Lê o corpo como JSON. Sem corpo: `missing` em ["body"] (input null); JSON ruim: `json_invalid` com a posição
	 * (`e.pos`) em que o `json.loads` do Python acharia o erro. Nos dois casos registra o erro e devolve null.
	 */
	public static JsonNode corpoJson(jakarta.servlet.http.HttpServletRequest request, Erros erros) {
		CorpoDoPedido lido = CorpoDoPedido.doAtributo(request);
		if (lido == null || lido.bytes().length == 0) {
			erros.adicionar("missing", loc("body"), "Field required", null);
			return null;
		}
		if (!lido.json()) {
			// strict_content_type: sem JSON no Content-Type o corpo vai como bytes até a validação do modelo
			erros.adicionar("model_attributes_type", loc("body"),
					"Input should be a valid dictionary or object to extract fields from", lido.bytes());
			return null;
		}
		return corpoJson(lido.texto(), erros);
	}

	/** O corpo já decodificado (CorpoDoPedido#texto): o 400 de bytes que não são UTF-8 sai antes, na decodificação. */
	static JsonNode corpoJson(String corpo, Erros erros) {
		var erro = DecodificadorJson.validar(corpo);
		if (erro == null) {
			try {
				JsonNode no = JSON.readTree(corpo);
				if (no != null && no.isNull()) {
					// O FastAPI trata o corpo `null` como corpo ausente: o campo obrigatório "body" está faltando
					erros.adicionar("missing", loc("body"), "Field required", null);
					return null;
				}
				if (no != null && !no.isMissingNode()) {
					return no;
				}
			}
			catch (JacksonException e) {
				// o Python aceita algo que o Jackson não (NaN): cai no erro abaixo
			}
			erro = new DecodificadorJson.Erro("Expecting value", 0);
		}
		var ctx = new LinkedHashMap<String, Object>();
		ctx.put("error", erro.msg());
		erros.adicionar("json_invalid", loc("body", erro.pos()), "JSON decode error", new LinkedHashMap<>(), ctx);
		return null;
	}

	/** `model_attributes_type` se não for objeto JSON; devolve o nó ou null. */
	public static JsonNode objeto(Erros erros, List<Object> loc, JsonNode no) {
		if (no != null && no.isObject()) {
			return no;
		}
		erros.adicionar("model_attributes_type", loc, "Input should be a valid dictionary or object to extract fields from",
				no);
		return null;
	}

	/** `missing` de um campo obrigatório; a entrada do erro é o objeto que o continha. */
	public static void faltando(Erros erros, List<Object> loc, JsonNode pai) {
		erros.adicionar("missing", loc, "Field required", pai);
	}

	/** extra="forbid": um `extra_forbidden` para cada chave fora de `permitidos`, na ordem do corpo. */
	public static void extraProibido(Erros erros, List<Object> locDoObjeto, JsonNode objeto, Set<String> permitidos) {
		for (String nome : objeto.propertyNames()) {
			if (!permitidos.contains(nome)) {
				erros.adicionar("extra_forbidden", loc(locDoObjeto, nome), "Extra inputs are not permitted",
						objeto.get(nome));
			}
		}
	}

	// --- tipos ---

	/**
	 * `str` com strip opcional, tamanho mínimo/máximo em pontos de código (null = sem limite) e padrão que tem de
	 * casar o texto todo (como o regex do pydantic: `$` não aceita "\n" no fim). O padrão vai no `ctx` como veio.
	 */
	public static String texto(Erros erros, List<Object> loc, JsonNode no, boolean strip, Integer minimo, Integer maximo,
			String padrao) {
		if (no == null || !no.isString()) {
			erros.adicionar("string_type", loc, "Input should be a valid string", no);
			return null;
		}
		String original = no.asString();
		String valor = strip ? strip(original) : original;
		int tamanho = valor.codePointCount(0, valor.length());
		if (minimo != null && tamanho < minimo) {
			erros.adicionar("string_too_short", loc,
					"String should have at least " + minimo + " character" + (minimo == 1 ? "" : "s"), original,
					ctx("min_length", minimo));
			return null;
		}
		if (maximo != null && tamanho > maximo) {
			erros.adicionar("string_too_long", loc,
					"String should have at most " + maximo + " character" + (maximo == 1 ? "" : "s"), original,
					ctx("max_length", maximo));
			return null;
		}
		if (padrao != null && !Pattern.compile(padrao).matcher(valor).matches()) {
			erros.adicionar("string_pattern_mismatch", loc, "String should match pattern '" + padrao + "'", original,
					ctx("pattern", padrao));
			return null;
		}
		return valor;
	}

	/**
	 * O pydantic-core não converte para UTF-8 um str com surrogate solto quando o campo tem restrição (strip, tamanho ou
	 * padrão): `string_unicode`. Um `str` simples passa e só falha na gravação do SQLite. Devolve true se registrou o erro.
	 */
	public static boolean surrogateSolto(Erros erros, List<Object> loc, JsonNode no) {
		if (no != null && no.isString() && PythonTexto.temSurrogateSolto(no.asString())) {
			erros.adicionar("string_unicode", loc, "Input should be a valid string, unable to parse raw data as a unicode string",
					no);
			return true;
		}
		return false;
	}

	/** `int` com ge/le, aceitando também texto numérico, float sem fração e booleano (lax). */
	public static Long inteiro(Erros erros, List<Object> loc, JsonNode no, long minimo, long maximo) {
		BigInteger valor = null;
		if (no != null && no.isIntegralNumber()) {
			valor = no.bigIntegerValue();
		}
		else if (no != null && no.isFloatingPointNumber()) {
			double d = no.doubleValue();
			if (Double.isNaN(d) || Double.isInfinite(d) || d != Math.floor(d)) {
				erros.adicionar("int_from_float", loc, "Input should be a valid integer, got a number with a fractional part",
						no);
				return null;
			}
			valor = new BigDecimal(d).toBigInteger();
		}
		else if (no != null && no.isBoolean()) {
			valor = no.booleanValue() ? BigInteger.ONE : BigInteger.ZERO;
		}
		else if (no != null && no.isString()) {
			String texto = strip(no.asString());
			if (!INTEIRO.matcher(texto).matches()) {
				erros.adicionar("int_parsing", loc, "Input should be a valid integer, unable to parse string as an integer",
						no);
				return null;
			}
			valor = new BigInteger(texto.startsWith("+") ? texto.substring(1) : texto);
		}
		else {
			erros.adicionar("int_type", loc, "Input should be a valid integer", no);
			return null;
		}
		return limites(erros, loc, valor, no, minimo, maximo);
	}

	/** O id do caminho: texto cru do pedido (o `input` do erro é esse texto), com ge/le. */
	public static Long inteiroDoCaminho(Erros erros, String nome, String bruto, long minimo, long maximo) {
		var loc = loc("path", nome);
		String texto = strip(bruto);
		if (!INTEIRO.matcher(texto).matches()) {
			erros.adicionar("int_parsing", loc, "Input should be a valid integer, unable to parse string as an integer",
					bruto);
			return null;
		}
		return limites(erros, loc, new BigInteger(texto.startsWith("+") ? texto.substring(1) : texto), bruto, minimo,
				maximo);
	}

	private static Long limites(Erros erros, List<Object> loc, BigInteger valor, Object entrada, long minimo,
			long maximo) {
		if (valor.compareTo(BigInteger.valueOf(minimo)) < 0) {
			erros.adicionar("greater_than_equal", loc, "Input should be greater than or equal to " + minimo, entrada,
					ctx("ge", minimo));
			return null;
		}
		if (valor.compareTo(BigInteger.valueOf(maximo)) > 0) {
			erros.adicionar("less_than_equal", loc, "Input should be less than or equal to " + maximo, entrada,
					ctx("le", maximo));
			return null;
		}
		return valor.longValue();
	}

	/**
	 * `bool` lax: true/false, 0/1 (inteiro ou float), e os textos 1/on/t/true/y/yes e 0/off/f/false/n/no em qualquer
	 * caixa, sem strip. Outro texto ou número é `bool_parsing`; qualquer outro tipo (inclusive null) é `bool_type`.
	 */
	public static Boolean booleano(Erros erros, List<Object> loc, JsonNode no) {
		if (no != null && no.isBoolean()) {
			return no.booleanValue();
		}
		if (no != null && no.isNumber()) {
			double d = no.doubleValue();
			if (d == 1.0) {
				return true;
			}
			if (d == 0.0) {
				return false;
			}
			return naoInterpreta(erros, loc, no);
		}
		if (no != null && no.isString()) {
			String chave = no.asString().toLowerCase(java.util.Locale.ROOT);
			if (VERDADEIROS.contains(chave)) {
				return true;
			}
			if (FALSOS.contains(chave)) {
				return false;
			}
			return naoInterpreta(erros, loc, no);
		}
		erros.adicionar("bool_type", loc, "Input should be a valid boolean", no);
		return null;
	}

	private static Boolean naoInterpreta(Erros erros, List<Object> loc, JsonNode no) {
		erros.adicionar("bool_parsing", loc, "Input should be a valid boolean, unable to interpret input", no);
		return null;
	}

	/**
	 * `StrictFloat` com `ge` e `allow_inf_nan=False`: inteiro e real passam; texto, bool, lista, objeto e nulo são
	 * `float_type`; NaN, infinito e o que estoura o double (1e400) são `finite_number`; abaixo de `minimo`,
	 * `greater_than_equal`. `-0.0` passa. `minimo` null = sem limite.
	 */
	public static Double realEstrito(Erros erros, List<Object> loc, JsonNode no, Double minimo) {
		if (no == null || !no.isNumber()) {
			erros.adicionar("float_type", loc, "Input should be a valid number", no);
			return null;
		}
		// DecimalNode (1e400) não cabe no double: o BigDecimal vira infinito, e o doubleValue() do nó lançaria
		double valor = no.isIntegralNumber() ? no.bigIntegerValue().doubleValue()
				: no.isBigDecimal() ? no.decimalValue().doubleValue() : no.doubleValue();
		if (!Double.isFinite(valor)) {
			erros.adicionar("finite_number", loc, "Input should be a finite number", no);
			return null;
		}
		if (minimo != null && valor < minimo) {
			String limite = minimo == Math.floor(minimo) ? String.valueOf(minimo.longValue()) : ReprDeFloat.repr(minimo);
			erros.adicionar("greater_than_equal", loc, "Input should be greater than or equal to " + limite, no,
					ctx("ge", minimo));
			return null;
		}
		return valor;
	}

	// --- parâmetros de consulta (o último valor vale, como no FastAPI; o texto segue o parser lax do pydantic) ---

	private static JsonNode textoDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, String nome) {
		String[] valores = requisicao.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : JSON.getNodeFactory().stringNode(valores[valores.length - 1]);
	}

	/** Inteiro opcional da query; null se ausente (ou inválido, com o erro em `erros`). */
	public static Long inteiroDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome,
			long minimo, long maximo) {
		JsonNode no = textoDaConsulta(requisicao, nome);
		return no == null ? null : inteiro(erros, loc("query", nome), no, minimo, maximo);
	}

	/** Bool opcional da query; null se ausente (ou inválido, com o erro em `erros`). */
	public static Boolean booleanoDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome) {
		JsonNode no = textoDaConsulta(requisicao, nome);
		return no == null ? null : booleano(erros, loc("query", nome), no);
	}

	/** Texto opcional da query com {@code max_length} (pontos de código); null se ausente. O erro leva o texto cru como entrada. */
	public static String textoDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome,
			int maximo) {
		JsonNode no = textoDaConsulta(requisicao, nome);
		return no == null ? null : texto(erros, loc("query", nome), no, false, null, maximo, null);
	}

	/** O {@code Literal[...]} do pydantic: só o texto exato vale. */
	public static String literal(Erros erros, List<Object> loc, JsonNode no, List<String> valores) {
		if (no != null && no.isString() && valores.contains(no.asString())) {
			return no.asString();
		}
		var citados = valores.stream().map(v -> "'" + v + "'").toList();
		String esperado = citados.size() == 1 ? citados.getFirst()
				: String.join(", ", citados.subList(0, citados.size() - 1)) + " or " + citados.getLast();
		erros.adicionar("literal_error", loc, "Input should be " + esperado, no, ctx("expected", esperado));
		return null;
	}

	/** {@code Literal} opcional da query; null se ausente (ou inválido, com o erro em {@code erros}). */
	public static String literalDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome,
			List<String> valores) {
		JsonNode no = textoDaConsulta(requisicao, nome);
		return no == null ? null : literal(erros, loc("query", nome), no, valores);
	}

	private static java.util.Map<String, Object> ctx(String chave, Object valor) {
		var mapa = new LinkedHashMap<String, Object>();
		mapa.put(chave, valor);
		return mapa;
	}
}
