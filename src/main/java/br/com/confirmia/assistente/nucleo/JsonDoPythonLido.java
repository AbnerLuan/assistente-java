package br.com.confirmia.assistente.nucleo;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * O {@code json.loads} e o {@code json.dumps} do Python (scanner em C, 3.13), no que o {@code para_exibicao} e o
 * {@code foi_migrada} precisam: o valor lido (Map, List, String, BigInteger, Double, Boolean ou null) e a reescrita byte a
 * byte, com e sem {@code ensure_ascii}. NaN e Infinity valem; chave repetida fica com a última, como o dict; aninhamento
 * fundo demais e inteiro acima de 4300 dígitos são erro (RecursionError e ValueError do Python). Compartilhado entre a spec 06
 * (histórico migrado) e a 09 (cabeçalho e payload do passe, D16).
 */
public final class JsonDoPythonLido {

	/** O mesmo teto do DecodificadorJson: o RecursionError do Python acontece perto dos 1000 níveis. */
	private static final int LIMITE_DE_ANINHAMENTO = 900;
	private static final int LIMITE_DE_DIGITOS = 4300;

	/** O ValueError do json.loads. */
	public static final class JsonInvalido extends RuntimeException {

		JsonInvalido() {
			super(null, null, false, false);
		}
	}

	private final String s;
	private int i;
	private int nivel;

	private JsonDoPythonLido(String texto) {
		this.s = texto;
	}

	public static Object ler(String texto) {
		var leitor = new JsonDoPythonLido(texto);
		leitor.espaco();
		Object valor = leitor.valor();
		leitor.espaco();
		if (leitor.i != texto.length()) {
			throw new JsonInvalido();
		}
		return valor;
	}

	/**
	 * O {@code json.loads(bytes)} de UTF-8: BOM aparado e surrogate solto aceito (surrogatepass). Bytes que não decodificam
	 * são {@link JsonInvalido}. UTF-16 e UTF-32 não são detectados (divergência aceita da D3 da spec 09): dão erro.
	 */
	public static Object lerBytes(byte[] corpo) {
		String texto;
		try {
			texto = CorpoDoPedido.decodificar(corpo);
		}
		catch (ErroHttp ilegivel) {
			throw new JsonInvalido();
		}
		return ler(texto);
	}

	private void espaco() {
		while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t' || s.charAt(i) == '\n' || s.charAt(i) == '\r')) {
			i++;
		}
	}

	private boolean comeca(String literal) {
		if (s.startsWith(literal, i)) {
			i += literal.length();
			return true;
		}
		return false;
	}

	private Object valor() {
		if (i >= s.length()) {
			throw new JsonInvalido();
		}
		char c = s.charAt(i);
		if (c == '"') {
			return texto();
		}
		if (c == '{' || c == '[') {
			if (++nivel > LIMITE_DE_ANINHAMENTO) {
				throw new JsonInvalido();
			}
			Object valor = c == '{' ? objeto() : lista();
			nivel--;
			return valor;
		}
		if (comeca("null")) {
			return null;
		}
		if (comeca("true")) {
			return Boolean.TRUE;
		}
		if (comeca("false")) {
			return Boolean.FALSE;
		}
		if (comeca("NaN")) {
			return Double.NaN;
		}
		if (comeca("Infinity")) {
			return Double.POSITIVE_INFINITY;
		}
		if (comeca("-Infinity")) {
			return Double.NEGATIVE_INFINITY;
		}
		return numero();
	}

	private Object numero() {
		int inicio = i;
		if (i < s.length() && s.charAt(i) == '-') {
			i++;
		}
		if (i < s.length() && s.charAt(i) == '0') {
			i++;
		}
		else if (i < s.length() && s.charAt(i) >= '1' && s.charAt(i) <= '9') {
			while (i < s.length() && digito(s.charAt(i))) {
				i++;
			}
		}
		else {
			throw new JsonInvalido();
		}
		int fimDoInteiro = i;
		boolean real = false;
		if (i + 1 < s.length() && s.charAt(i) == '.' && digito(s.charAt(i + 1))) {
			real = true;
			i++;
			while (i < s.length() && digito(s.charAt(i))) {
				i++;
			}
		}
		if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
			int j = i + 1;
			if (j < s.length() && (s.charAt(j) == '+' || s.charAt(j) == '-')) {
				j++;
			}
			if (j < s.length() && digito(s.charAt(j))) {
				real = true;
				while (j < s.length() && digito(s.charAt(j))) {
					j++;
				}
				i = j;
			}
		}
		if (real) {
			return Double.parseDouble(s.substring(inicio, i));
		}
		if (fimDoInteiro - inicio - (s.charAt(inicio) == '-' ? 1 : 0) > LIMITE_DE_DIGITOS) {
			throw new JsonInvalido();
		}
		return new BigInteger(s.substring(inicio, fimDoInteiro));
	}

	private static boolean digito(char c) {
		return c >= '0' && c <= '9';
	}

	private String texto() {
		i++;
		var saida = new StringBuilder();
		while (true) {
			if (i >= s.length()) {
				throw new JsonInvalido();
			}
			char c = s.charAt(i++);
			if (c == '"') {
				return saida.toString();
			}
			if (c < ' ') {
				throw new JsonInvalido();
			}
			if (c != '\\') {
				saida.append(c);
				continue;
			}
			if (i >= s.length()) {
				throw new JsonInvalido();
			}
			char e = s.charAt(i++);
			switch (e) {
				case '"', '\\', '/' -> saida.append(e);
				case 'b' -> saida.append('\b');
				case 'f' -> saida.append('\f');
				case 'n' -> saida.append('\n');
				case 'r' -> saida.append('\r');
				case 't' -> saida.append('\t');
				case 'u' -> {
					if (i + 4 > s.length()) {
						throw new JsonInvalido();
					}
					int unidade = 0;
					for (int k = 0; k < 4; k++) {
						int d = Character.digit(s.charAt(i + k), 16);
						if (d < 0 || s.charAt(i + k) > 'f') {
							throw new JsonInvalido();
						}
						unidade = unidade * 16 + d;
					}
					i += 4;
					saida.append((char) unidade);
				}
				default -> throw new JsonInvalido();
			}
		}
	}

	private Map<String, Object> objeto() {
		i++;
		var mapa = new LinkedHashMap<String, Object>();
		espaco();
		if (i < s.length() && s.charAt(i) == '}') {
			i++;
			return mapa;
		}
		while (true) {
			if (i >= s.length() || s.charAt(i) != '"') {
				throw new JsonInvalido();
			}
			String chave = texto();
			espaco();
			if (i >= s.length() || s.charAt(i) != ':') {
				throw new JsonInvalido();
			}
			i++;
			espaco();
			mapa.put(chave, valor());
			espaco();
			if (i < s.length() && s.charAt(i) == '}') {
				i++;
				return mapa;
			}
			if (i >= s.length() || s.charAt(i) != ',') {
				throw new JsonInvalido();
			}
			i++;
			espaco();
		}
	}

	private List<Object> lista() {
		i++;
		var itens = new ArrayList<Object>();
		espaco();
		if (i < s.length() && s.charAt(i) == ']') {
			i++;
			return itens;
		}
		while (true) {
			itens.add(valor());
			espaco();
			if (i < s.length() && s.charAt(i) == ']') {
				i++;
				return itens;
			}
			if (i >= s.length() || s.charAt(i) != ',') {
				throw new JsonInvalido();
			}
			i++;
			espaco();
		}
	}

	// --- json.dumps ---

	/** {@code json.dumps(valor, ensure_ascii=...)} com os separadores padrão ({@code ", "} e {@code ": "}). */
	public static String dumps(Object valor, boolean soAscii) {
		var saida = new StringBuilder();
		escrever(saida, valor, soAscii, ", ", ": ");
		return saida.toString();
	}

	/** {@code json.dumps(valor, ensure_ascii=..., separators=(",", ":"))}: sem espaço depois das vírgulas e dos dois-pontos. */
	public static String dumpsCompacto(Object valor, boolean soAscii) {
		var saida = new StringBuilder();
		escrever(saida, valor, soAscii, ",", ":");
		return saida.toString();
	}

	@SuppressWarnings("unchecked")
	private static void escrever(StringBuilder saida, Object valor, boolean soAscii, String sepItem, String sepChave) {
		if (valor == null) {
			saida.append("null");
		}
		else if (valor instanceof String texto) {
			aspas(saida, texto, soAscii);
		}
		else if (valor instanceof Boolean b) {
			saida.append(b ? "true" : "false");
		}
		else if (valor instanceof Double d) {
			saida.append(d.isNaN() ? "NaN" : d.isInfinite() ? (d > 0 ? "Infinity" : "-Infinity") : ReprDeFloat.repr(d));
		}
		else if (valor instanceof List<?> itens) {
			saida.append('[');
			for (int k = 0; k < itens.size(); k++) {
				if (k > 0) {
					saida.append(sepItem);
				}
				escrever(saida, itens.get(k), soAscii, sepItem, sepChave);
			}
			saida.append(']');
		}
		else if (valor instanceof Map<?, ?> mapa) {
			saida.append('{');
			boolean primeiro = true;
			for (var entrada : ((Map<String, Object>) mapa).entrySet()) {
				if (!primeiro) {
					saida.append(sepItem);
				}
				primeiro = false;
				aspas(saida, entrada.getKey(), soAscii);
				saida.append(sepChave);
				escrever(saida, entrada.getValue(), soAscii, sepItem, sepChave);
			}
			saida.append('}');
		}
		else {
			saida.append(valor);
		}
	}

	private static void aspas(StringBuilder saida, String texto, boolean soAscii) {
		saida.append('"');
		for (int k = 0; k < texto.length(); k++) {
			char c = texto.charAt(k);
			switch (c) {
				case '"' -> saida.append("\\\"");
				case '\\' -> saida.append("\\\\");
				case '\n' -> saida.append("\\n");
				case '\r' -> saida.append("\\r");
				case '\t' -> saida.append("\\t");
				case '\b' -> saida.append("\\b");
				case '\f' -> saida.append("\\f");
				default -> {
					if (c < ' ' || (soAscii && c > '~')) {
						saida.append(String.format("\\u%04x", (int) c));
					}
					else {
						saida.append(c);
					}
				}
			}
		}
		saida.append('"');
	}
}
