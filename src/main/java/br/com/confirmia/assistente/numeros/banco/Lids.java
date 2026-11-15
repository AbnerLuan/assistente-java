package br.com.confirmia.assistente.numeros.banco;

/** canal.normalizar_lid: vazio vira null; sem "@" ganha "@lid". */
public final class Lids {

	private Lids() {
	}

	public static String normalizarLid(String lid) {
		String limpo = lid == null ? "" : lid.strip();
		if (limpo.isEmpty()) {
			return null;
		}
		return limpo.contains("@") ? limpo : limpo + "@lid";
	}
}
