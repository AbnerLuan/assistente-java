package br.com.confirmia.assistente.servicos;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/** O {@code validar_headers} do rotas.py (:1206-1228): cada regra com a mensagem do Python. */
public final class HeadersDeServico {

	/** tchar da RFC 7230 (só ASCII). */
	private static final Pattern NOME_HEADER = Pattern.compile("[!#$%&'*+\\-.^_`|~0-9A-Za-z]+");
	/** Os que o próprio cliente HTTP monta. */
	private static final Set<String> DO_CLIENTE = Set.of("host", "content-length", "transfer-encoding", "connection",
			"keep-alive", "upgrade", "te", "trailer", "proxy-connection");

	private HeadersDeServico() {
	}

	public static Map<String, String> validar(Map<String, String> headers) {
		var limpos = new LinkedHashMap<String, String>();
		var vistos = new HashSet<String>();
		for (var entrada : headers.entrySet()) {
			String nome = entrada.getKey();
			String valor = entrada.getValue();
			String repr = PythonTexto.repr(nome);
			if (!NOME_HEADER.matcher(nome).matches()) {
				throw new IllegalArgumentException(
						"Nome de header inválido: " + repr + ". Use só letras, dígitos e !#$%&'*+-.^_`|~");
			}
			String minusculo = nome.toLowerCase(Locale.ROOT);
			if (DO_CLIENTE.contains(minusculo)) {
				throw new IllegalArgumentException(
						"O header " + repr + " é controlado pelo cliente HTTP e não pode ser definido");
			}
			if (!vistos.add(minusculo)) {
				throw new IllegalArgumentException("O header " + repr
						+ " aparece mais de uma vez (maiúsculas e minúsculas não diferenciam)");
			}
			String aparado = apararEspacoETab(valor);
			if (!valor.isEmpty() && aparado.isEmpty()) {
				throw new IllegalArgumentException("O valor do header " + repr + " só tem espaços");
			}
			if (aparado.chars().anyMatch(c -> c > 127)) {
				throw new IllegalArgumentException("O valor do header " + repr + " tem caracteres fora do ASCII "
						+ "(acentos, emoji): o cliente HTTP não consegue enviá-lo");
			}
			if (aparado.chars().anyMatch(c -> c != '\t' && (c < ' ' || c == 0x7f))) {
				throw new IllegalArgumentException("O valor do header " + repr
						+ " tem caracteres de controle (quebra de linha, \\x00...)");
			}
			limpos.put(nome, aparado);
		}
		return limpos;
	}

	private static String apararEspacoETab(String valor) {
		int inicio = 0;
		int fim = valor.length();
		while (inicio < fim && (valor.charAt(inicio) == ' ' || valor.charAt(inicio) == '\t')) {
			inicio++;
		}
		while (fim > inicio && (valor.charAt(fim - 1) == ' ' || valor.charAt(fim - 1) == '\t')) {
			fim--;
		}
		return valor.substring(inicio, fim);
	}
}
