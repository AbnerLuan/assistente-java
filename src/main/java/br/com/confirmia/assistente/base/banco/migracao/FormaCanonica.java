package br.com.confirmia.assistente.base.banco.migracao;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A forma canônica de uma linha, calculada igual dos dois lados da conferência (o que se grava e o que se lê de volta do PostgreSQL): cada
 * campo vira {@code tag + bytes UTF-8 + ":" + valor} (o tamanho evita que um valor imite o separador), a linha é o SHA-256 dos campos juntos
 * e a tabela é a SOMA (módulo 2^256) dos hashes das linhas, que não depende da ordem em que as linhas são lidas.
 */
final class FormaCanonica {

	private static final BigInteger MODULO = BigInteger.ONE.shiftLeft(256);
	private static final JsonMapper ESCAPE = JsonMapper.builder().build();

	private FormaCanonica() {
	}

	/** Soma (módulo 2^256) dos hashes das linhas de uma tabela. */
	static final class HashDaTabela {

		private BigInteger soma = BigInteger.ZERO;

		void somar(List<TipoDaColuna> tipos, @Nullable Object[] valores) {
			soma = soma.add(new BigInteger(1, hashDaLinha(tipos, valores))).mod(MODULO);
		}

		String hex() {
			return String.format("%064x", soma);
		}
	}

	static byte[] hashDaLinha(List<TipoDaColuna> tipos, @Nullable Object[] valores) {
		var campos = new StringBuilder();
		for (int i = 0; i < valores.length; i++) {
			campo(campos, tipos.get(i), valores[i]);
		}
		try {
			return MessageDigest.getInstance("SHA-256").digest(campos.toString().getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException impossivel) {
			throw new IllegalStateException(impossivel);
		}
	}

	private static void campo(StringBuilder saida, TipoDaColuna tipo, @Nullable Object valor) {
		if (valor == null) {
			saida.append("N0:");
			return;
		}
		String texto = switch (tipo) {
			case TEXTO, DATA -> (String) valor;
			case INTEIRO, BOOLEANO -> valor.toString();
			case REAL -> Double.toString((Double) valor);
			// a data entra como o TEXTO que a API mostra (origem: o texto cru; destino: o que a borda devolveria), então um texto
			// que a borda não reproduz diverge
			case INSTANTE -> (String) valor;
			// json guarda o texto (a ordem das chaves chega à API): hash do texto cru; jsonb, da forma canônica
			case JSON -> valor instanceof ConversaoDeValor.Json json ? json.texto() : (String) valor;
			case JSONB -> valor instanceof ConversaoDeValor.Json json ? json.canonico() : (String) valor;
		};
		saida.append(tipo.name().charAt(0)).append(texto.getBytes(StandardCharsets.UTF_8).length).append(':').append(texto);
	}

	/** JSON com chaves em ordem, números como decimal sem zeros à direita e strings escapadas igual: o mesmo para o texto de origem e para o jsonb. */
	static String json(JsonNode no) {
		var saida = new StringBuilder();
		json(no, saida);
		return saida.toString();
	}

	private static void json(JsonNode no, StringBuilder saida) {
		if (no.isObject()) {
			var ordenado = new TreeMap<String, JsonNode>();
			no.properties().forEach(e -> ordenado.put(e.getKey(), e.getValue()));
			saida.append('{');
			boolean primeiro = true;
			for (var e : ordenado.entrySet()) {
				saida.append(primeiro ? "" : ",").append(texto(e.getKey())).append(':');
				json(e.getValue(), saida);
				primeiro = false;
			}
			saida.append('}');
		}
		else if (no.isArray()) {
			saida.append('[');
			for (int i = 0; i < no.size(); i++) {
				saida.append(i == 0 ? "" : ",");
				json(no.get(i), saida);
			}
			saida.append(']');
		}
		else if (no.isNumber()) {
			BigDecimal numero = no.decimalValue();
			saida.append(numero.signum() == 0 ? "0" : numero.stripTrailingZeros().toPlainString());
		}
		else if (no.isString()) {
			saida.append(texto(no.stringValue()));
		}
		else {
			saida.append(no.isBoolean() ? Boolean.toString(no.booleanValue()) : "null");
		}
	}

	private static String texto(String valor) {
		return ESCAPE.writeValueAsString(valor);
	}
}
