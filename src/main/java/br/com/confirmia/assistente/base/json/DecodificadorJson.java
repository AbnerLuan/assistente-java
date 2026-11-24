package br.com.confirmia.assistente.base.json;

/**
 * Só valida: acha o primeiro erro de um texto JSON no mesmo ponto em que o `json.loads` do Python 3.13 o acha
 * (json/decoder.py), em índice de ponto de código. O FastAPI devolve esse `e.pos` no `loc` do `json_invalid`, e o
 * Jackson localiza o erro em outro lugar (vírgula final, por exemplo). Aceita o que o Python aceita (NaN, Infinity).
 */
public final class DecodificadorJson {

	/** O erro do decodificador: a mensagem do Python (e.msg) e a posição (e.pos). */
	public record Erro(String msg, int pos) {
	}

	private static final class Falha extends RuntimeException {

		private final Erro erro;

		Falha(String msg, int pos) {
			super(msg, null, false, false);
			this.erro = new Erro(msg, pos);
		}
	}

	private static final int LIMITE_DE_ANINHAMENTO = 900;

	private final int[] s;
	private int nivel;

	private DecodificadorJson(int[] pontos) {
		this.s = pontos;
	}

	/** null se o texto é um documento JSON válido para o Python. */
	public static Erro validar(String texto) {
		int[] pontos = texto.codePoints().toArray();
		var d = new DecodificadorJson(pontos);
		try {
			int fim = d.ws(0);
			fim = d.ws(d.valor(fim));
			if (fim != pontos.length) {
				throw new Falha("Extra data", fim);
			}
			return null;
		}
		catch (Falha f) {
			return f.erro;
		}
	}

	private int at(int i) {
		return i >= 0 && i < s.length ? s[i] : -1;
	}

	private static boolean branco(int c) {
		return c == ' ' || c == '\t' || c == '\n' || c == '\r';
	}

	private static boolean digito(int c) {
		return c >= '0' && c <= '9';
	}

	private int ws(int i) {
		while (i < s.length && branco(s[i])) {
			i++;
		}
		return i;
	}

	private boolean comeca(int i, String literal) {
		for (int k = 0; k < literal.length(); k++) {
			if (at(i + k) != literal.charAt(k)) {
				return false;
			}
		}
		return true;
	}

	/** O _scan_once: devolve o índice depois do valor. */
	private int valor(int i) {
		int c = at(i);
		if (c == -1) {
			throw new Falha("Expecting value", i);
		}
		if (c == '"') {
			return cadeia(i + 1);
		}
		if (c == '{' || c == '[') {
			if (++nivel > LIMITE_DE_ANINHAMENTO) {
				throw new Falha("Expecting value", i);
			}
			int fim = c == '{' ? objeto(i + 1) : array(i + 1);
			nivel--;
			return fim;
		}
		if (c == 'n' && comeca(i, "null")) {
			return i + 4;
		}
		if (c == 't' && comeca(i, "true")) {
			return i + 4;
		}
		if (c == 'f' && comeca(i, "false")) {
			return i + 5;
		}
		int fim = numero(i);
		if (fim >= 0) {
			return fim;
		}
		if (c == 'N' && comeca(i, "NaN")) {
			return i + 3;
		}
		if (c == 'I' && comeca(i, "Infinity")) {
			return i + 8;
		}
		if (c == '-' && comeca(i, "-Infinity")) {
			return i + 9;
		}
		throw new Falha("Expecting value", i);
	}

	/** -?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][-+]?[0-9]+)?; -1 se não casa. */
	private int numero(int i) {
		int j = i;
		if (at(j) == '-') {
			j++;
		}
		if (at(j) == '0') {
			j++;
		}
		else if (at(j) >= '1' && at(j) <= '9') {
			while (digito(at(++j))) {
				// consome
			}
		}
		else {
			return -1;
		}
		if (at(j) == '.' && digito(at(j + 1))) {
			j++;
			while (digito(at(j))) {
				j++;
			}
		}
		if (at(j) == 'e' || at(j) == 'E') {
			int k = j + 1;
			if (at(k) == '+' || at(k) == '-') {
				k++;
			}
			if (digito(at(k))) {
				while (digito(at(k))) {
					k++;
				}
				j = k;
			}
		}
		return j;
	}

	/** JSONObject: `i` é o índice depois do "{". */
	private int objeto(int i) {
		int fim = i;
		int prox = at(fim);
		if (prox != '"') {
			if (branco(prox)) {
				fim = ws(fim);
				prox = at(fim);
			}
			if (prox == '}') {
				return fim + 1;
			}
			if (prox != '"') {
				throw new Falha("Expecting property name enclosed in double quotes", fim);
			}
		}
		fim++;
		while (true) {
			fim = cadeia(fim);
			if (at(fim) != ':') {
				fim = ws(fim);
				if (at(fim) != ':') {
					throw new Falha("Expecting ':' delimiter", fim);
				}
			}
			fim = valor(ws(fim + 1));
			fim = ws(fim);
			prox = at(fim);
			fim++;
			if (prox == '}') {
				return fim;
			}
			if (prox != ',') {
				throw new Falha("Expecting ',' delimiter", fim - 1);
			}
			int virgula = fim - 1;
			fim = ws(fim);
			prox = at(fim);
			fim++;
			if (prox != '"') {
				if (prox == '}') {
					throw new Falha("Illegal trailing comma before end of object", virgula);
				}
				throw new Falha("Expecting property name enclosed in double quotes", fim - 1);
			}
		}
	}

	/** JSONArray: `i` é o índice depois do "[". */
	private int array(int i) {
		int fim = i;
		int prox = at(fim);
		if (branco(prox)) {
			fim = ws(fim);
			prox = at(fim);
		}
		if (prox == ']') {
			return fim + 1;
		}
		while (true) {
			fim = valor(fim);
			fim = ws(fim);
			prox = at(fim);
			fim++;
			if (prox == ']') {
				return fim;
			}
			if (prox != ',') {
				throw new Falha("Expecting ',' delimiter", fim - 1);
			}
			int virgula = fim - 1;
			fim = ws(fim);
			if (at(fim) == ']') {
				throw new Falha("Illegal trailing comma before end of array", virgula);
			}
		}
	}

	private static boolean hex(int c) {
		return digito(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
	}

	/** O _decode_uXXXX: `pos` é o índice do "u"; devolve o valor ou falha em `pos`. */
	private int uXXXX(int pos) {
		int valor = 0;
		for (int k = 1; k <= 4; k++) {
			int c = at(pos + k);
			if (!hex(c)) {
				throw new Falha("Invalid \\uXXXX escape", pos);
			}
			valor = valor * 16 + Character.digit(c, 16);
		}
		return valor;
	}

	/** py_scanstring: `i` é o índice depois da aspa que abre; devolve o índice depois da que fecha. */
	private int cadeia(int i) {
		int inicio = i - 1;
		int fim = i;
		while (true) {
			int k = fim;
			while (k < s.length && s[k] != '"' && s[k] != '\\' && s[k] >= 0x20) {
				k++;
			}
			if (k >= s.length) {
				throw new Falha("Unterminated string starting at", inicio);
			}
			fim = k + 1;
			if (s[k] == '"') {
				return fim;
			}
			if (s[k] != '\\') {
				throw new Falha("Invalid control character at", k);
			}
			int esc = at(fim);
			if (esc == -1) {
				throw new Falha("Unterminated string starting at", inicio);
			}
			if (esc != 'u') {
				if ("\"\\/bfnrt".indexOf(esc) < 0) {
					throw new Falha("Invalid \\escape", k);
				}
				fim++;
			}
			else {
				int unidade = uXXXX(fim);
				fim += 5;
				if (unidade >= 0xd800 && unidade <= 0xdbff && at(fim) == '\\' && at(fim + 1) == 'u') {
					int baixo = uXXXX(fim + 1);
					if (baixo >= 0xdc00 && baixo <= 0xdfff) {
						fim += 6;
					}
				}
			}
		}
	}
}
