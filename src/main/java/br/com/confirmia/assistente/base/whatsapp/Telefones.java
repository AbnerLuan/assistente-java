package br.com.confirmia.assistente.base.whatsapp;

/** Telefone como o WhatsApp o usa: só os dígitos ASCII, sem formatação. */
public final class Telefones {

	private Telefones() {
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
