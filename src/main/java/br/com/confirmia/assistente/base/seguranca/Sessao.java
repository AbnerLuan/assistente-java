package br.com.confirmia.assistente.base.seguranca;

import tools.jackson.databind.JsonNode;

/**
 * Quem fez o pedido. O dono (sub "admin") não tem usuarioId e aparece como "master" na auditoria. Para o usuário,
 * {@code nome}, {@code versao} (versao_sessao) e {@code trocarSenha} são os do banco no momento do pedido; {@code claims}
 * é o payload do token (o renovar lê o login original dele).
 */
public record Sessao(Long usuarioId, String login, boolean trocarSenha, String nome, long versao, JsonNode claims) {

	public static final String ATRIBUTO = "assistente.sessao";
	public static final String LOGIN_MASTER = "master";

	public Sessao(Long usuarioId, String login, boolean trocarSenha) {
		this(usuarioId, login, trocarSenha, null, 0, null);
	}

	public boolean dono() {
		return usuarioId == null;
	}
}
