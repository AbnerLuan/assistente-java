package br.com.confirmia.assistente.base.equipe;

import java.util.List;

import org.springframework.stereotype.Component;

import org.jspecify.annotations.Nullable;

/**
 * A porta da tela Pessoas (spec U5, U24) para quem está fora de {@code base.equipe}: o {@link RepositorioDaEquipe} só é usado por {@code base.equipe}, {@code base.cliente},
 * {@code base.seguranca} e {@code sessao} (regra de arquitetura); o que a tela precisa passa por aqui, sem o hash da senha em nenhuma resposta.
 */
@Component
public class PessoasDaEquipe {

	/** Uma linha da tela: nunca o hash da senha. */
	public record Pessoa(long id, String login, String nome, String papel, boolean ativo, boolean trocarSenha, @Nullable String ultimoLoginEm) {
	}

	private final RepositorioDaEquipe equipe;

	PessoasDaEquipe(RepositorioDaEquipe equipe) {
		this.equipe = equipe;
	}

	/** Todos os membros, ativos ou não, o dono primeiro. */
	public List<Pessoa> todas() {
		return equipe.listar().stream().map(m -> new Pessoa(m.id(), m.login(), m.nome(), m.papel(), m.ativo(), m.trocarSenha(), m.ultimoLoginEm())).toList();
	}

	/** Se já existe membro com este login (já normalizado); o gatilho da V10 ainda decide a corrida e o login de usuário de painel. */
	public boolean loginJaUsado(String login) {
		return equipe.porLogin(login).isPresent();
	}

	/** Cria o membro {@code equipe} com a senha provisória (já em hash). {@code DuplicateKeyException} se o login já existe em qualquer das duas camadas. */
	public long criar(String login, String nome, String senhaHash) {
		return equipe.criarMembro(login, nome, senhaHash);
	}

	public boolean mudarAtivo(long id, boolean ativo) {
		return equipe.mudarAtivo(id, ativo);
	}

	public boolean redefinirSenhaProvisoria(long id, String senhaHash) {
		return equipe.redefinirSenhaProvisoria(id, senhaHash);
	}
}
