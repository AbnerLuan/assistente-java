package br.com.confirmia.assistente.sessao;

/**
 * Base dos testes da camada da equipe pela API (spec F4, F4a): o dono da semente (id 1, login {@code dono}, senha {@code assistente.teste.senha-do-dono} dos testes) já está no
 * banco compartilhado (a {@code PostgresDeTeste.limpar} o recoloca a cada teste); os outros membros e as mudanças no dono vão por SQL como dono do schema, na camada.
 */
public abstract class BaseDaEquipe extends BaseDeSessao {

	protected static final long DONO_ID = 1;

	protected String tokenDaEquipe(long id, long versao) {
		return assinarMapa(padrao("e:" + id, versao));
	}

	protected String tokenDoDonoDaEquipe() {
		return tokenDaEquipe(DONO_ID, 1);
	}

	/** Roda como dono do schema, na camada da equipe (o RLS forçado vale para ele). */
	protected static void naEquipe(String... comandos) {
		BaseDaEquipeAjuda.naEquipe(comandos);
	}

	protected static String naEquipeTexto(String consulta) {
		return BaseDaEquipeAjuda.naEquipeTexto(consulta);
	}

	/** Um membro {@code equipe}, ativo, com a senha {@link #SENHA} (o hash do Python), sem troca pendente. Devolve o id. */
	protected long membroDaEquipe(String login) {
		naEquipe("INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) VALUES ('" + login + "', '" + login
				+ "', '" + HASH_PY
				+ "', 'equipe', false, now(), now())");
		return Long.parseLong(naEquipeTexto("SELECT id FROM equipe.membro WHERE login = '" + login + "'"));
	}

	protected static long versaoDoMembro(long id) {
		return Long.parseLong(naEquipeTexto("SELECT versao_sessao FROM equipe.membro WHERE id = " + id));
	}
}
