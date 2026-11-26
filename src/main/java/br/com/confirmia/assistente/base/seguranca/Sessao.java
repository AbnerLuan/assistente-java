package br.com.confirmia.assistente.base.seguranca;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import tools.jackson.databind.JsonNode;

/**
 * Quem fez o pedido. O dono do painel não tem usuarioId: desde a F4 é um membro da equipe Deu Retorno ({@code equipe} preenchida; o {@code login} é
 * {@code equipe:<login>}, o que a auditoria grava) e o antigo {@code master} (sub "admin") vale como o membro {@code dono}. Para o usuário, {@code nome},
 * {@code versao} (versao_sessao) e {@code trocarSenha} são os do banco no momento do pedido; {@code claims} é o payload do token (o renovar lê o login original
 * dele).
 */
public record Sessao(@Nullable Long usuarioId, String login, boolean trocarSenha, @Nullable String nome, long versao, @Nullable JsonNode claims,
		@Nullable SessaoDaEquipe equipe) {

	public static final String ATRIBUTO = "assistente.sessao";
	public static final String LOGIN_MASTER = "master";
	/** O prefixo do login de um membro da equipe na auditoria (spec F4, D7). */
	public static final String PREFIXO_DA_EQUIPE = "equipe:";

	public Sessao(@Nullable Long usuarioId, String login, boolean trocarSenha) {
		this(usuarioId, login, trocarSenha, null, 0, null, null);
	}

	public Sessao(@Nullable Long usuarioId, String login, boolean trocarSenha, @Nullable String nome, long versao, @Nullable JsonNode claims) {
		this(usuarioId, login, trocarSenha, nome, versao, claims, null);
	}

	/** O dono do painel: sem usuário. Vale para todo membro da equipe (e para o {@code master} de antes da F4). */
	public boolean dono() {
		return usuarioId == null;
	}

	public boolean daEquipe() {
		return equipe != null;
	}
}
