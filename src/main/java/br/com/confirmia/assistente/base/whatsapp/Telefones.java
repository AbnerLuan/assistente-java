package br.com.confirmia.assistente.base.whatsapp;

import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/** Telefone como o WhatsApp o usa: só os dígitos ASCII, sem formatação, e a normalização dos números do Brasil (55 + DDD + número). */
public final class Telefones {

	/** Os DDDs em uso no Brasil (lista da Anatel). */
	private static final Set<String> DDDS = Set.of("11", "12", "13", "14", "15", "16", "17", "18", "19", "21", "22", "24", "27", "28", "31", "32", "33", "34",
			"35", "37", "38",
			"41", "42", "43", "44", "45", "46", "47", "48", "49", "51", "53", "54", "55", "61", "62", "63", "64", "65", "66", "67", "68", "69", "71", "73",
			"74", "75", "77", "79",
			"81", "82", "83", "84", "85", "86", "87", "88", "89", "91", "92", "93", "94", "95", "96", "97", "98", "99");

	private static final Pattern PONTUACAO = Pattern.compile("[()\\s+.\\-]");
	private static final Pattern SO_DIGITOS = Pattern.compile("[0-9]+");

	/** Um telefone E.164 brasileiro só com dígitos, ou o motivo da recusa; um dos dois é nulo. */
	public record Brasileiro(@Nullable String telefone, @Nullable String motivo) {
	}

	private Telefones() {
	}

	/** O DDD (dois dígitos) existe no Brasil. */
	public static boolean dddValido(String ddd) {
		return DDDS.contains(ddd);
	}

	/**
	 * Normaliza um valor para o formato da conexão ({@code 55} + DDD + número), com a regra do envio em massa (envio_massa.py:75-108): 10 ou 11 dígitos ganham o 55; 12 ou 13 precisam
	 * começar por 55; o DDD não tem zero; o número tem 8 dígitos (começa por 2 a 5) ou 9 (começa por 9). Tipo que não é texto não tem dígitos.
	 */
	public static Brasileiro normalizar(@Nullable Object valor) {
		String digitos = valor instanceof String texto ? soDigitos(texto) : "";
		if (digitos.isEmpty()) {
			return new Brasileiro(null, "sem_digitos");
		}
		if (digitos.length() == 10 || digitos.length() == 11) {
			digitos = "55" + digitos;
		}
		else if (digitos.length() == 12 || digitos.length() == 13) {
			if (!digitos.startsWith("55")) {
				return new Brasileiro(null, "fora_do_brasil");
			}
		}
		else {
			return new Brasileiro(null, "tamanho_invalido");
		}
		String ddd = digitos.substring(2, 4);
		String local = digitos.substring(4);
		if (ddd.indexOf('0') >= 0) {
			return new Brasileiro(null, "ddd_invalido");
		}
		if (local.length() == 8) {
			if ("2345".indexOf(local.charAt(0)) < 0) {
				return new Brasileiro(null, "numero_invalido");
			}
		}
		else if (local.charAt(0) != '9') {
			return new Brasileiro(null, "numero_invalido");
		}
		return new Brasileiro(digitos, null);
	}

	/**
	 * O celular do formulário de ativação (D8): 11 dígitos (DDD + 9 + oito), com ou sem o 55 na frente, sem outro caractere além da pontuação do telefone. DDD fora da lista da Anatel, sem o 9,
	 * tamanho errado e os nove dígitos do número todos iguais são recusados. Devolve {@code 55} + 11 dígitos, ou nulo.
	 */
	public static @Nullable String celular(String texto) {
		String limpo = PONTUACAO.matcher(texto).replaceAll("");
		if (!SO_DIGITOS.matcher(limpo).matches()) {
			return null;
		}
		if (limpo.length() == 13 && limpo.startsWith("55")) {
			limpo = limpo.substring(2);
		}
		if (limpo.length() != 11 || !dddValido(limpo.substring(0, 2)) || limpo.charAt(2) != '9') {
			return null;
		}
		String numero = limpo.substring(2);
		if (numero.chars().distinct().count() == 1) {
			return null;
		}
		return "55" + limpo;
	}

	/** Só os dígitos {@code 0-9} do texto; nulo vira vazio. Dígito de outro alfabeto não é telefone. */
	public static String soDigitos(String texto) {
		if (texto == null) {
			return "";
		}
		var saida = new StringBuilder(texto.length());
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c >= '0' && c <= '9') {
				saida.append(c);
			}
		}
		return saida.toString();
	}
}
