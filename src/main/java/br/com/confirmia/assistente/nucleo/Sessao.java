package br.com.confirmia.assistente.nucleo;

/** Quem fez o pedido. O dono (sub "admin") não tem usuarioId e aparece como "master" na auditoria. */
public record Sessao(Long usuarioId, String login, boolean trocarSenha) {

	public static final String ATRIBUTO = "assistente.sessao";
	public static final String LOGIN_MASTER = "master";

	public boolean dono() {
		return usuarioId == null;
	}
}
