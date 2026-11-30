package br.com.confirmia.assistente.sessao.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** painel_usuario e painel_permissao (db.py:874-915). O hash da senha só sai por {@link #paraLogin} e {@link #senhaDe}. */
@Component
public class RepositorioDeUsuarios {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	/** Sem senha_hash: é o que a sessão e as rotas leem. */
	private static final String COLUNAS = "id, login, nome, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em, "
			+ "ultimo_login_em";
	private static final RowMapper<Usuario> MAPEADOR = (rs, i) -> new Usuario(rs.getLong("id"), rs.getString("login"),
			rs.getString("nome"), rs.getBoolean("ativo"), rs.getBoolean("trocar_senha"), rs.getLong("versao_sessao"),
			rs.getString("criado_em"), rs.getString("atualizado_em"), rs.getString("ultimo_login_em"), null);

	/** {@code senhaHash} só vem preenchido na leitura do login. */
	public record Usuario(long id, String login, String nome, boolean ativo, boolean trocarSenha, long versaoSessao,
			String criadoEm, String atualizadoEm, String ultimoLoginEm, String senhaHash) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;

	public RepositorioDeUsuarios(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
	}

	/** O db.agora() do Python: hora local do processo, em segundos. */
	public String agora() {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	public Optional<Usuario> obter(long id) {
		return jdbc.sql("SELECT " + COLUNAS + " FROM painel_usuario WHERE id = ?").param(id).query(MAPEADOR).optional();
	}

	public List<Usuario> listar() {
		return jdbc.sql("SELECT " + COLUNAS + " FROM painel_usuario ORDER BY login").query(MAPEADOR).list();
	}

	/** O usuário com o hash da senha, só para conferir a senha no login. */
	public Optional<Usuario> paraLogin(String login) {
		return jdbc.sql("SELECT " + COLUNAS + ", senha_hash FROM painel_usuario WHERE login = ?")
				.param(login)
				.query((rs, i) -> {
					var u = MAPEADOR.mapRow(rs, i);
					return new Usuario(u.id(), u.login(), u.nome(), u.ativo(), u.trocarSenha(), u.versaoSessao(),
							u.criadoEm(), u.atualizadoEm(), u.ultimoLoginEm(), rs.getString("senha_hash"));
				})
				.optional();
	}

	/**
	 * O hash do usuário só se a sessão ainda é a da versão dada: no Python a leitura do token e a do hash são do mesmo
	 * turno do laço de eventos, e aqui, com pedidos em paralelo, uma troca no meio não pode virar "senha atual errada".
	 */
	public Optional<String> senhaDe(long id, long versaoSessao) {
		return jdbc.sql("SELECT senha_hash FROM painel_usuario WHERE id = ? AND versao_sessao = ?")
				.params(id, versaoSessao)
				.query(String.class)
				.optional();
	}

	public Map<String, String> permissoesGravadas(long id) {
		var mapa = new java.util.LinkedHashMap<String, String>();
		jdbc.sql("SELECT funcao, nivel FROM painel_permissao WHERE usuario_id = ? ORDER BY funcao")
				.param(id)
				.query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)})
				.list()
				.forEach(par -> mapa.put(par[0], par[1]));
		return mapa;
	}

	public void registrarLogin(long id) {
		jdbc.sql("UPDATE painel_usuario SET ultimo_login_em = ? WHERE id = ?").params(agora(), id).update();
	}

	/**
	 * O login já é de outro usuário deste cliente ou de um membro da equipe (spec F4, D4)? O RLS esconde a camada da equipe do cliente, então a pergunta a ela vai
	 * pela função {@code login_da_equipe(text)} do resolvedor, que só devolve verdadeiro ou falso.
	 */
	public boolean loginExiste(String login, Long exceto) {
		// IS DISTINCT FROM: com exceto null, nenhum id é excluído da conferência
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM painel_usuario WHERE login = ? AND id IS DISTINCT FROM ?) OR login_da_equipe(?)")
				.params(login, exceto, login)
				.query(Boolean.class)
				.single();
	}

	/**
	 * Cria com a grade, numa transação; 0 se outro pedido criou o mesmo login no meio (ON CONFLICT) ou se um membro da equipe nasceu com ele entre a conferência
	 * e o INSERT (o gatilho da V10 responde 23505, que o ON CONFLICT não pega).
	 */
	public long criar(String login, String nome, String senhaHash, boolean ativo, Map<String, String> grade) {
		try {
			return criarNaTransacao(login, nome, senhaHash, ativo, grade);
		}
		catch (org.springframework.dao.DuplicateKeyException loginDeMembro) {
			return 0L;
		}
	}

	private long criarNaTransacao(String login, String nome, String senhaHash, boolean ativo, Map<String, String> grade) {
		String momento = agora();
		Long id = transacao.execute(status -> {
			Long novo = jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, ativo, criado_em, atualizado_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(login) DO NOTHING RETURNING id")
					.params(login, nome, senhaHash, ativo, momento, momento)
					.query(Long.class)
					.optional()
					.orElse(null);
			if (novo == null) {
				return 0L;
			}
			gravarGrade(novo, grade);
			return novo;
		});
		return id == null ? 0L : id;
	}

	/** Atualiza só os campos enviados (nomes de coluna vêm do código, nunca do usuário) e, se vier, a grade inteira. */
	public void atualizar(long id, Map<String, Object> campos, boolean derrubarSessao, @org.jspecify.annotations.Nullable Map<String, String> grade) {
		transacao.executeWithoutResult(status -> {
			if (!campos.isEmpty() || grade != null) {
				var sql = new StringBuilder("UPDATE painel_usuario SET ");
				var valores = new ArrayList<Object>();
				campos.forEach((coluna, valor) -> {
					sql.append(coluna).append(" = ?, ");
					valores.add(valor);
				});
				sql.append("atualizado_em = ?").append(derrubarSessao ? ", versao_sessao = versao_sessao + 1" : "")
						.append(" WHERE id = ?");
				valores.add(agora());
				valores.add(id);
				jdbc.sql(sql.toString()).params(valores).update();
			}
			if (grade != null) {
				gravarGrade(id, grade);
			}
		});
	}

	/** Troca a grade inteira: o que não vier é `nenhum` (sem linha). Chame dentro de uma transação. */
	private void gravarGrade(long id, Map<String, String> grade) {
		jdbc.sql("DELETE FROM painel_permissao WHERE usuario_id = ?").param(id).update();
		grade.forEach((funcao, nivel) -> jdbc.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?) "
				+ "ON CONFLICT(usuario_id, funcao) DO UPDATE SET nivel = excluded.nivel")
				.params(id, funcao, nivel)
				.update());
	}

	/** As permissões vão junto (ON DELETE CASCADE); a auditoria fica, com o login gravado. */
	public void excluir(long id) {
		jdbc.sql("DELETE FROM painel_usuario WHERE id = ?").param(id).update();
	}

	/** Senha provisória: troca no próximo login e derruba as sessões abertas. Falso se o usuário sumiu. */
	public boolean redefinirSenha(long id, String senhaHash) {
		return jdbc.sql("UPDATE painel_usuario SET senha_hash = ?, trocar_senha = TRUE, versao_sessao = versao_sessao + 1, "
				+ "atualizado_em = ? WHERE id = ?")
				.params(senhaHash, agora(), id)
				.update() > 0;
	}

	/** A troca da própria senha, só se a sessão ainda é a atual (uma redefinição no meio ganha). */
	public boolean trocarSenha(long id, long versaoDaSessao, String senhaHash) {
		return jdbc.sql("UPDATE painel_usuario SET senha_hash = ?, trocar_senha = FALSE, versao_sessao = versao_sessao + 1, "
				+ "atualizado_em = ? WHERE id = ? AND ativo AND versao_sessao = ?")
				.params(senhaHash, agora(), id, versaoDaSessao)
				.update() > 0;
	}
}
