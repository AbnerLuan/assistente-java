package br.com.confirmia.assistente.webhook;

import tools.jackson.databind.JsonNode;

/** jid_valido, resolver_jid, resolver_autor, identidade, telefone/lid do jid e limpar_nome (spec 03). Esqueleto. */
public final class Jids {

	private Jids() {
	}

	public static boolean valido(String jid) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	/** "" quando não dá para endereçar. */
	public static String resolverJid(JsonNode key) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	/** "" quando o autor é inválido (só informativo). */
	public static String resolverAutor(JsonNode key, String jid) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	/** canal.identidade: a forma comparável de um jid (null se não houver). */
	public static String identidade(String jid) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	public static String telefoneDoJid(String jid) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	public static String lidDoJid(String jid) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	public static String limparNome(String nome) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}
}
