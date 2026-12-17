package br.com.confirmia.assistente.base.equipe.leads;

import java.util.Optional;
import java.util.Set;

/**
 * O WhatsApp do lead (spec LD, LD2): tira tudo que não é dígito, aceita com ou sem {@code 55}, confere o DDD numa lista fixa dos DDDs brasileiros e exige o formato brasileiro depois dele: 9 dígitos começando em 9 (celular) ou 8 dígitos começando em 2 a 5 (fixo).
 * O resultado é sempre {@code 55} + DDD + número, só dígitos. Sem {@code 55} são 10 ou 11 dígitos; com ele, 12 ou 13 (um número de 11 dígitos que começa com 55 é do DDD 55).
 */
public final class NumeroDeWhatsapp {

	/** Os DDDs em uso no Brasil. */
	private static final Set<String> DDDS = Set.of("11", "12", "13", "14", "15", "16", "17", "18", "19", "21", "22", "24", "27", "28", "31", "32", "33", "34",
			"35", "37",
			"38", "41", "42", "43", "44", "45", "46", "47", "48", "49", "51", "53", "54", "55", "61", "62", "63", "64", "65", "66", "67", "68", "69", "71",
			"73", "74", "75",
			"77", "79", "81", "82", "83", "84", "85", "86", "87", "88", "89", "91", "92", "93", "94", "95", "96", "97", "98", "99");

	private NumeroDeWhatsapp() {
	}

	/** Só os dígitos do texto (a busca por número usa o mesmo corte). */
	public static String soDigitos(String texto) {
		var saida = new StringBuilder(texto.length());
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c >= '0' && c <= '9') {
				saida.append(c);
			}
		}
		return saida.toString();
	}

	/** O número normalizado ({@code 5542999999999}), ou vazio se não é um WhatsApp brasileiro válido. */
	public static Optional<String> normalizar(String texto) {
		String digitos = soDigitos(texto);
		String nacional;
		if (digitos.length() == 10 || digitos.length() == 11) {
			nacional = digitos;
		}
		else if ((digitos.length() == 12 || digitos.length() == 13) && digitos.startsWith("55")) {
			nacional = digitos.substring(2);
		}
		else {
			return Optional.empty();
		}
		if (!DDDS.contains(nacional.substring(0, 2))) {
			return Optional.empty();
		}
		char primeiro = nacional.charAt(2);
		boolean celular = nacional.length() == 11 && primeiro == '9';
		boolean fixo = nacional.length() == 10 && primeiro >= '2' && primeiro <= '5';
		return celular || fixo ? Optional.of("55" + nacional) : Optional.empty();
	}
}
