package br.com.confirmia.assistente.sessao;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

/**
 * O leitor de JSON do {@code model_validate_json} do pydantic-core 2.46.5 (o jiter, em Rust), sobre BYTES, para as mensagens
 * {@code Invalid JSON: <erro> at line L column C} do corpo do trocar passe (D8 da spec 09). É outro leitor que o
 * {@link JsonDoPythonLido} ({@code json.loads}): o texto dos erros e a posição são os do jiter, com a coluna contada em bytes.
 * Aceita NaN, Infinity e -Infinity; chave repetida fica com a última; inteiro acima de 4300 dígitos é erro; 201 níveis de
 * contêiner é o máximo. O valor lido é Map, List, String, BigInteger, Double, Boolean ou null.
 *
 * <p>
 * A posição de cada erro foi conferida contra o .venv do Python (jiter: o índice é o do byte que falhou, mais um). Os casos
 * esquisitos: o UTF-8 inválido de uma string só é achado no fecho dela, sobre a fita já decodificada (os escapes contam pelo
 * que viram), e
 * o número de mais de 4300 dígitos aponta para {@code min(fim, início + 4302)}.
 */
public final class JsonDoJiter {

	private static final int LIMITE_DE_NIVEIS = 201;
	private static final int LIMITE_DE_DIGITOS = 4300;

	/** O {@code json_invalid} do pydantic: a mensagem é a do 422. */
	public static final class JsonInvalido extends RuntimeException {

		JsonInvalido(String mensagem) {
			super(mensagem, null, false, false);
		}
	}

	private final byte[] d;
	private int i;

	private JsonDoJiter(byte[] dados) {
		this.d = dados;
	}

	public static Object ler(byte[] corpo) {
		var leitor = new JsonDoJiter(corpo);
		leitor.espaco();
		Object valor = leitor.valor(0);
		leitor.espaco();
		if (leitor.i < corpo.length) {
			throw leitor.erro("trailing characters", leitor.i + 1);
		}
		return valor;
	}

	// --- erros ---

	/** {@code find} é o índice que o jiter reporta; a linha conta os \n antes dele e a coluna parte do começo da linha. */
	private JsonInvalido erro(String texto, int find) {
		int linha = 1;
		int inicioDaLinha = 0;
		for (int k = 0; k < d.length && k < find; k++) {
			if (d[k] == '\n') {
				linha++;
				inicioDaLinha = k + 1;
			}
		}
		return new JsonInvalido("Invalid JSON: " + texto + " at line " + linha + " column " + (find - inicioDaLinha));
	}

	private JsonInvalido fimDoValor() {
		return erro("EOF while parsing a value", d.length);
	}

	// --- estrutura ---

	private void espaco() {
		while (i < d.length && (d[i] == ' ' || d[i] == '\t' || d[i] == '\n' || d[i] == '\r')) {
			i++;
		}
	}

	private Object valor(int nivel) {
		if (i >= d.length) {
			throw fimDoValor();
		}
		int c = d[i];
		switch (c) {
			case '"' :
				return texto();
			case '{' :
				return objeto(nivel);
			case '[' :
				return lista(nivel);
			case 't' :
				ident("true");
				return Boolean.TRUE;
			case 'f' :
				ident("false");
				return Boolean.FALSE;
			case 'n' :
				ident("null");
				return null;
			case 'N' :
				ident("NaN");
				return Double.NaN;
			case 'I' :
				ident("Infinity");
				return Double.POSITIVE_INFINITY;
			default :
				if (c == '-' || (c >= '0' && c <= '9')) {
					return numero();
				}
				throw erro("expected value", i + 1);
		}
	}

	private Map<String, Object> objeto(int nivel) {
		if (nivel + 1 > LIMITE_DE_NIVEIS) {
			throw erro("recursion limit exceeded", i + 1);
		}
		i++;
		var mapa = new LinkedHashMap<String, Object>();
		espaco();
		if (i >= d.length) {
			throw erro("EOF while parsing an object", d.length);
		}
		if (d[i] == '}') {
			i++;
			return mapa;
		}
		if (d[i] != '"') {
			throw erro("key must be a string", i + 1);
		}
		while (true) {
			String chave = texto();
			espaco();
			if (i >= d.length) {
				throw erro("EOF while parsing an object", d.length);
			}
			if (d[i] != ':') {
				throw erro("expected `:`", i + 1);
			}
			i++;
			espaco();
			mapa.put(chave, valor(nivel + 1));
			espaco();
			if (i >= d.length) {
				throw erro("EOF while parsing an object", d.length);
			}
			if (d[i] == '}') {
				i++;
				return mapa;
			}
			if (d[i] != ',') {
				throw erro("expected `,` or `}`", i + 1);
			}
			i++;
			espaco();
			if (i >= d.length) {
				throw fimDoValor();
			}
			if (d[i] == '}') {
				throw erro("trailing comma", i + 1);
			}
			if (d[i] != '"') {
				throw erro("key must be a string", i + 1);
			}
		}
	}

	private List<Object> lista(int nivel) {
		if (nivel + 1 > LIMITE_DE_NIVEIS) {
			throw erro("recursion limit exceeded", i + 1);
		}
		i++;
		var itens = new ArrayList<Object>();
		espaco();
		if (i >= d.length) {
			throw erro("EOF while parsing a list", d.length);
		}
		if (d[i] == ']') {
			i++;
			return itens;
		}
		while (true) {
			itens.add(valor(nivel + 1));
			espaco();
			if (i >= d.length) {
				throw erro("EOF while parsing a list", d.length);
			}
			if (d[i] == ']') {
				i++;
				return itens;
			}
			if (d[i] != ',') {
				throw erro("expected `,` or `]`", i + 1);
			}
			i++;
			espaco();
			if (i >= d.length) {
				throw fimDoValor();
			}
			if (d[i] == ']') {
				throw erro("trailing comma", i + 1);
			}
		}
	}

	/** true, false, null, NaN e Infinity: o primeiro byte que difere do esperado é o erro; um prefixo certo no fim do corpo é EOF. */
	private void ident(String esperado) {
		int inicio = i;
		int n = esperado.length();
		int disponiveis = Math.min(n, d.length - inicio);
		for (int p = 0; p < disponiveis; p++) {
			if (d[inicio + p] != esperado.charAt(p)) {
				throw erro("expected ident", inicio + p + 1);
			}
		}
		if (disponiveis < n) {
			throw fimDoValor();
		}
		i = inicio + n;
	}

	// --- números ---

	private static boolean digito(int c) {
		return c >= '0' && c <= '9';
	}

	private Object numero() {
		int inicio = i;
		if (d[i] == '-') {
			i++;
			if (i >= d.length) {
				throw fimDoValor();
			}
			if (d[i] == 'I') {
				ident("Infinity");
				return Double.NEGATIVE_INFINITY;
			}
		}
		if (!digito(d[i])) {
			throw erro("invalid number", i + 1);
		}
		if (d[i] == '0') {
			i++;
			if (i < d.length && digito(d[i])) {
				throw erro("invalid number", i + 1);
			}
		}
		else {
			int primeiro = i;
			while (i < d.length && digito(d[i])) {
				i++;
			}
			if (i - primeiro > LIMITE_DE_DIGITOS) {
				throw erro("number out of range", Math.min(d.length, inicio + LIMITE_DE_DIGITOS + 2));
			}
		}
		int fimDoInteiro = i;
		boolean real = false;
		if (i < d.length && d[i] == '.') {
			real = true;
			i++;
			digitosObrigatorios();
		}
		if (i < d.length && (d[i] == 'e' || d[i] == 'E')) {
			real = true;
			i++;
			if (i >= d.length) {
				throw fimDoValor();
			}
			if (d[i] == '+' || d[i] == '-') {
				i++;
			}
			digitosObrigatorios();
		}
		String texto = new String(d, inicio, i - inicio, StandardCharsets.US_ASCII);
		if (real) {
			return Double.parseDouble(texto);
		}
		return new BigInteger(texto.substring(0, fimDoInteiro - inicio));
	}

	private void digitosObrigatorios() {
		if (i >= d.length) {
			throw fimDoValor();
		}
		if (!digito(d[i])) {
			throw erro("invalid number", i + 1);
		}
		while (i < d.length && digito(d[i])) {
			i++;
		}
	}

	// --- strings ---

	private String texto() {
		int comeco = i + 1;
		i = comeco;
		var saida = new ByteArrayOutputStream();
		while (true) {
			if (i >= d.length) {
				throw erro("EOF while parsing a string", d.length);
			}
			int c = d[i] & 0xFF;
			if (c == '"') {
				break;
			}
			if (c < 0x20) {
				throw erro("control character (\\u0000-\\u001F) found while parsing a string", i + 1);
			}
			if (c != '\\') {
				saida.write(c);
				i++;
				continue;
			}
			escape(saida);
		}
		// O jiter valida a fita (o texto já com os escapes decodificados) só no fecho: o índice do erro é o começo do
		// conteúdo mais o valid_up_to dela, mais dois
		byte[] fita = saida.toByteArray();
		int invalido = primeiroUtf8Invalido(fita);
		if (invalido >= 0) {
			throw erro("invalid unicode code point", comeco + invalido + 2);
		}
		i++;
		return new String(fita, StandardCharsets.UTF_8);
	}

	/** Em {@code i} está a barra; deixa {@code i} depois do escape. */
	private void escape(ByteArrayOutputStream saida) {
		int barra = i;
		if (barra + 1 >= d.length) {
			throw erro("EOF while parsing a string", d.length);
		}
		int e = d[barra + 1];
		switch (e) {
			case '"', '\\', '/' -> saida.write(e);
			case 'b' -> saida.write('\b');
			case 'f' -> saida.write('\f');
			case 'n' -> saida.write('\n');
			case 'r' -> saida.write('\r');
			case 't' -> saida.write('\t');
			case 'u' -> {
				int primeira = quatroHex(barra + 2);
				int fim = barra + 6;
				int ponto = primeira;
				if (primeira >= 0xDC00 && primeira <= 0xDFFF) {
					throw erro("lone leading surrogate in hex escape", fim);
				}
				if (primeira >= 0xD800 && primeira <= 0xDBFF) {
					if (fim >= d.length) {
						throw erro("EOF while parsing a string", d.length);
					}
					if (d[fim] != '\\') {
						throw erro("unexpected end of hex escape", fim + 1);
					}
					if (fim + 1 >= d.length) {
						throw erro("EOF while parsing a string", d.length);
					}
					if (d[fim + 1] != 'u') {
						throw erro("unexpected end of hex escape", fim + 2);
					}
					int segunda = quatroHex(fim + 2);
					fim += 6;
					if (segunda < 0xDC00 || segunda > 0xDFFF) {
						throw erro("lone leading surrogate in hex escape", fim);
					}
					ponto = 0x10000 + ((primeira - 0xD800) << 10) + (segunda - 0xDC00);
				}
				saida.writeBytes(new String(Character.toChars(ponto)).getBytes(StandardCharsets.UTF_8));
				i = fim;
				return;
			}
			default -> throw erro("invalid escape", barra + 2);
		}
		i = barra + 2;
	}

	/** Quatro dígitos hexadecimais em {@code de}: menos de quatro bytes até o fim é EOF; o byte errado é invalid escape. */
	private int quatroHex(int de) {
		if (de + 4 > d.length) {
			throw erro("EOF while parsing a string", d.length);
		}
		int valor = 0;
		for (int k = 0; k < 4; k++) {
			int c = d[de + k];
			int digito = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
			if (digito < 0) {
				throw erro("invalid escape", de + k + 1);
			}
			valor = valor * 16 + digito;
		}
		return valor;
	}

	/** O {@code valid_up_to} do {@code from_utf8} do Rust, em índice da fita; -1 se o trecho é UTF-8 válido. */
	private static int primeiroUtf8Invalido(byte[] d) {
		int k = 0;
		int ate = d.length;
		while (k < ate) {
			int c = d[k] & 0xFF;
			int tamanho;
			int minimo = 0x80;
			int maximo = 0xBF;
			if (c < 0x80) {
				k++;
				continue;
			}
			else if (c >= 0xC2 && c <= 0xDF) {
				tamanho = 2;
			}
			else if (c >= 0xE0 && c <= 0xEF) {
				tamanho = 3;
				if (c == 0xE0) {
					minimo = 0xA0;
				}
				else if (c == 0xED) {
					maximo = 0x9F;
				}
			}
			else if (c >= 0xF0 && c <= 0xF4) {
				tamanho = 4;
				if (c == 0xF0) {
					minimo = 0x90;
				}
				else if (c == 0xF4) {
					maximo = 0x8F;
				}
			}
			else {
				return k;
			}
			if (k + tamanho > ate) {
				return k;
			}
			int segundo = d[k + 1] & 0xFF;
			if (segundo < minimo || segundo > maximo) {
				return k;
			}
			for (int m = 2; m < tamanho; m++) {
				if ((d[k + m] & 0xC0) != 0x80) {
					return k;
				}
			}
			k += tamanho;
		}
		return -1;
	}
}
