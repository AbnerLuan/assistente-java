package br.com.confirmia.assistente.base.erro;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.seguranca.CorpoDoPedido;
import br.com.confirmia.assistente.base.json.DecodificadorJson;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.texto.TextoGravavel;
import br.com.confirmia.assistente.base.json.ReprDeFloat;
import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validação à mão de corpo, caminho e consulta (até as specs de módulo passarem para Bean Validation, ADR-005). O JSON do
 * corpo é estrito: `int` só aceita número inteiro e `bool` só `true`/`false`; só o texto da URL (caminho e consulta) é
 * convertido. Cada auxiliar devolve o valor ou, se inválido, registra o erro (`loc` e `msg`) em {@link Erros} e devolve
 * null. `loc` é o caminho do campo, por exemplo {@code loc("body", "instancia")}.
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
	 * Lê o corpo como JSON. Sem corpo: "Field required" em ["body"]; JSON ruim: "JSON decode error" em ["body"]. Nos
	 * dois casos registra o erro e devolve null.
	 */
	public static JsonNode corpoJson(jakarta.servlet.http.HttpServletRequest request, Erros erros) {
		return corpoJson(request, erros, true);
	}

	/**
	 * Como {@link #corpoJson(jakarta.servlet.http.HttpServletRequest, Erros)}; {@code recusarNul} false só para a rota que já recusa o NUL
	 * com a própria mensagem (controle) e a mantém.
	 */
	public static JsonNode corpoJson(jakarta.servlet.http.HttpServletRequest request, Erros erros, boolean recusarNul) {
		CorpoDoPedido lido = CorpoDoPedido.doAtributo(request);
		if (lido == null || lido.bytes().length == 0) {
			erros.adicionar(loc("body"), "Field required");
			return null;
		}
		if (!lido.json()) {
			// strict_content_type: sem JSON no Content-Type o corpo vai como bytes até a validação do modelo
			erros.adicionar(loc("body"), "Input should be a valid dictionary or object to extract fields from");
			return null;
		}
		JsonNode no = corpoJson(lido.texto(), erros);
		if (no != null && recusarNul) {
			erros.vigiarNul(no);
		}
		return no;
	}

	/** O corpo já decodificado (CorpoDoPedido#texto): o 400 de bytes que não são UTF-8 sai antes, na decodificação. */
	public static JsonNode corpoJson(String corpo, Erros erros) {
		if (DecodificadorJson.validar(corpo) == null) {
			try {
				JsonNode no = JSON.readTree(corpo);
				if (no != null && no.isNull()) {
					// O FastAPI trata o corpo `null` como corpo ausente: o campo obrigatório "body" está faltando
					erros.adicionar(loc("body"), "Field required");
					return null;
				}
				if (no != null && !no.isMissingNode()) {
					return no;
				}
			}
			catch (JacksonException e) {
				// o Python aceita algo que o Jackson não (NaN): cai no erro abaixo
			}
		}
		erros.adicionar(loc("body"), "JSON decode error");
		return null;
	}

	/**
	 * O PostgreSQL não grava NUL em texto: qualquer texto do corpo (valor ou nome de chave) com U+0000 vira 422, sem gravar nada
	 * (decisão do dono, 2026-11-24, estendida a todo texto livre da API). Conferido em {@link Erros#lancarSeHouver()}, depois da
	 * validação do modelo: o erro de campo com mensagem própria (header, por exemplo) vence.
	 */
	static void recusarNul(JsonNode no) {
		if (no.isString()) {
			TextoGravavel.exigirSemNul(no.asString());
		}
		else if (no.isObject()) {
			for (var campo : no.properties()) {
				TextoGravavel.exigirSemNul(campo.getKey());
				recusarNul(campo.getValue());
			}
		}
		else if (no.isArray()) {
			for (JsonNode item : no) {
				recusarNul(item);
			}
		}
	}

	/** O nó se for objeto JSON; senão registra o erro e devolve null. */
	public static JsonNode objeto(Erros erros, List<Object> loc, JsonNode no) {
		if (no != null && no.isObject()) {
			return no;
		}
		erros.adicionar(loc, "Input should be a valid dictionary or object to extract fields from");
		return null;
	}

	/** Campo obrigatório que não veio. */
	public static void faltando(Erros erros, List<Object> loc) {
		erros.adicionar(loc, "Field required");
	}

	/** extra="forbid": um `extra_forbidden` para cada chave fora de `permitidos`, na ordem do corpo. */
	public static void extraProibido(Erros erros, List<Object> locDoObjeto, JsonNode objeto, Set<String> permitidos) {
		for (String nome : objeto.propertyNames()) {
			if (!permitidos.contains(nome)) {
				erros.adicionar(loc(locDoObjeto, nome), "Extra inputs are not permitted");
			}
		}
	}

	// --- tipos ---

	/**
	 * `str` com strip opcional, tamanho mínimo/máximo em pontos de código (null = sem limite) e padrão que tem de
	 * casar o texto todo (como o regex do pydantic: `$` não aceita "\n" no fim).
	 */
	public static String texto(Erros erros, List<Object> loc, JsonNode no, boolean strip, @org.jspecify.annotations.Nullable Integer minimo,
			@org.jspecify.annotations.Nullable Integer maximo, @org.jspecify.annotations.Nullable String padrao) {
		if (no == null || !no.isString()) {
			erros.adicionar(loc, "Input should be a valid string");
			return null;
		}
		String original = no.asString();
		String valor = strip ? strip(original) : original;
		int tamanho = valor.codePointCount(0, valor.length());
		if (minimo != null && tamanho < minimo) {
			erros.adicionar(loc, "String should have at least " + minimo + " character" + (minimo == 1 ? "" : "s"));
			return null;
		}
		if (maximo != null && tamanho > maximo) {
			erros.adicionar(loc, "String should have at most " + maximo + " character" + (maximo == 1 ? "" : "s"));
			return null;
		}
		if (padrao != null && !Pattern.compile(padrao).matcher(valor).matches()) {
			erros.adicionar(loc, "String should match pattern '" + padrao + "'");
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
			erros.adicionar(loc, "Input should be a valid string, unable to parse raw data as a unicode string");
			return true;
		}
		return false;
	}

	/** `int` com ge/le: só número inteiro do JSON (nada de texto, real nem booleano). */
	public static Long inteiro(Erros erros, List<Object> loc, JsonNode no, long minimo, long maximo) {
		if (no == null || !no.isIntegralNumber()) {
			erros.adicionar(loc, "Input should be a valid integer");
			return null;
		}
		return limites(erros, loc, no.bigIntegerValue(), minimo, maximo);
	}

	/** O inteiro de um texto da URL (caminho ou consulta), com ge/le: sinal opcional e dígitos, com espaços nas pontas. */
	public static Long inteiroDeTexto(Erros erros, List<Object> loc, String bruto, long minimo, long maximo) {
		String texto = strip(bruto);
		if (!INTEIRO.matcher(texto).matches()) {
			erros.adicionar(loc, "Input should be a valid integer, unable to parse string as an integer");
			return null;
		}
		return limites(erros, loc, new BigInteger(texto.startsWith("+") ? texto.substring(1) : texto), minimo, maximo);
	}

	/** O id do caminho, com ge/le. */
	public static Long inteiroDoCaminho(Erros erros, String nome, String bruto, long minimo, long maximo) {
		return inteiroDeTexto(erros, loc("path", nome), bruto, minimo, maximo);
	}

	private static Long limites(Erros erros, List<Object> loc, BigInteger valor, long minimo, long maximo) {
		if (valor.compareTo(BigInteger.valueOf(minimo)) < 0) {
			erros.adicionar(loc, "Input should be greater than or equal to " + minimo);
			return null;
		}
		if (valor.compareTo(BigInteger.valueOf(maximo)) > 0) {
			erros.adicionar(loc, "Input should be less than or equal to " + maximo);
			return null;
		}
		return valor.longValue();
	}

	/** `bool` do JSON: só `true` ou `false` (nada de texto nem número). */
	public static Boolean booleano(Erros erros, List<Object> loc, JsonNode no) {
		if (no != null && no.isBoolean()) {
			return no.booleanValue();
		}
		erros.adicionar(loc, "Input should be a valid boolean");
		return null;
	}

	/** O bool de um texto da URL: 1/on/t/true/y/yes e 0/off/f/false/n/no em qualquer caixa, sem strip. */
	private static Boolean booleanoDeTexto(Erros erros, List<Object> loc, String texto) {
		String chave = texto.toLowerCase(java.util.Locale.ROOT);
		if (VERDADEIROS.contains(chave)) {
			return true;
		}
		if (FALSOS.contains(chave)) {
			return false;
		}
		erros.adicionar(loc, "Input should be a valid boolean, unable to interpret input");
		return null;
	}

	/**
	 * `StrictFloat` com `ge` e `allow_inf_nan=False`: inteiro e real passam; texto, bool, lista, objeto e nulo são
	 * `float_type`; NaN, infinito e o que estoura o double (1e400) são `finite_number`; abaixo de `minimo`,
	 * `greater_than_equal`. `-0.0` passa. `minimo` null = sem limite.
	 */
	public static Double realEstrito(Erros erros, List<Object> loc, JsonNode no, Double minimo) {
		if (no == null || !no.isNumber()) {
			erros.adicionar(loc, "Input should be a valid number");
			return null;
		}
		// DecimalNode (1e400) não cabe no double: o BigDecimal vira infinito, e o doubleValue() do nó lançaria
		double valor = no.isIntegralNumber() ? no.bigIntegerValue().doubleValue()
				: no.isBigDecimal() ? no.decimalValue().doubleValue() : no.doubleValue();
		if (!Double.isFinite(valor)) {
			erros.adicionar(loc, "Input should be a finite number");
			return null;
		}
		if (minimo != null && valor < minimo) {
			String limite = minimo == Math.floor(minimo) ? String.valueOf(minimo.longValue()) : ReprDeFloat.repr(minimo);
			erros.adicionar(loc, "Input should be greater than or equal to " + limite);
			return null;
		}
		return valor;
	}

	// --- parâmetros de consulta (o último valor vale, como no FastAPI; o texto da URL é convertido) ---

	private static String ultimoDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, String nome) {
		String[] valores = requisicao.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : valores[valores.length - 1];
	}

	/** Inteiro opcional da query; null se ausente (ou inválido, com o erro em `erros`). */
	public static Long inteiroDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome,
			long minimo, long maximo) {
		String texto = ultimoDaConsulta(requisicao, nome);
		return texto == null ? null : inteiroDeTexto(erros, loc("query", nome), texto, minimo, maximo);
	}

	/** Bool opcional da query; null se ausente (ou inválido, com o erro em `erros`). */
	public static Boolean booleanoDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome) {
		String texto = ultimoDaConsulta(requisicao, nome);
		return texto == null ? null : booleanoDeTexto(erros, loc("query", nome), texto);
	}

	/** Texto opcional da query com {@code max_length} (pontos de código); null se ausente. */
	public static String textoDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome,
			int maximo) {
		String texto = ultimoDaConsulta(requisicao, nome);
		return texto == null ? null : texto(erros, loc("query", nome), JSON.getNodeFactory().stringNode(texto), false, null, maximo, null);
	}

	/** O {@code Literal[...]} do pydantic: só o texto exato vale. */
	public static String literal(Erros erros, List<Object> loc, JsonNode no, List<String> valores) {
		if (no != null && no.isString() && valores.contains(no.asString())) {
			return no.asString();
		}
		var citados = valores.stream().map(v -> "'" + v + "'").toList();
		String esperado = citados.size() == 1 ? citados.getFirst()
				: String.join(", ", citados.subList(0, citados.size() - 1)) + " or " + citados.getLast();
		erros.adicionar(loc, "Input should be " + esperado);
		return null;
	}

	/** {@code Literal} opcional da query; null se ausente (ou inválido, com o erro em {@code erros}). */
	public static String literalDaConsulta(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros, String nome,
			List<String> valores) {
		String texto = ultimoDaConsulta(requisicao, nome);
		return texto == null ? null : literal(erros, loc("query", nome), JSON.getNodeFactory().stringNode(texto), valores);
	}
}
