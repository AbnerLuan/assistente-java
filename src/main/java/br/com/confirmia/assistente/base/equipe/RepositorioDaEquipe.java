package br.com.confirmia.assistente.base.equipe;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;

/**
 * {@code equipe.membro} (spec F4, D4): toda leitura e escrita roda na camada da equipe ({@link ContextoDoCliente#naCamadaDaEquipe}), o único lugar em que o
 * RLS da camada deixa passar. O hash da senha só sai por {@link #porLogin}, {@link #porId} e {@link #senhaDe}, e nunca vai para log nem resposta.
 */
@Component
public class RepositorioDaEquipe {

	private static final String COLUNAS = "id, login, nome, senha_hash, papel, ativo, versao_sessao, trocar_senha";
	private static final RowMapper<MembroDaEquipe> MAPEADOR = (rs, i) -> new MembroDaEquipe(rs.getLong("id"), rs.getString("login"), rs.getString("nome"),
			PapelDaEquipe.deValor(rs.getString("papel")), rs.getBoolean("ativo"), rs.getLong("versao_sessao"), rs.getBoolean("trocar_senha"),
			rs.getString("senha_hash"));

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDaEquipe(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public Optional<MembroDaEquipe> porId(long id) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("SELECT " + COLUNAS + " FROM equipe.membro WHERE id = ?").param(id).query(MAPEADOR).optional());
	}

	/** O membro com este login (já normalizado), ativo ou não. */
	public Optional<MembroDaEquipe> porLogin(String login) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("SELECT " + COLUNAS + " FROM equipe.membro WHERE login = ?").param(login).query(MAPEADOR).optional());
	}

	/** O membro {@code dono} da instalação (no máximo um), ativo ou não. */
	public Optional<MembroDaEquipe> dono() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT " + COLUNAS + " FROM equipe.membro WHERE papel = 'dono'").query(MAPEADOR).optional());
	}

	/**
	 * O hash do membro só se a sessão ainda é a da versão dada (uma troca no meio não pode virar "senha atual errada"), como o
	 * {@code RepositorioDeUsuarios.senhaDe}.
	 */
	public Optional<String> senhaDe(long id, long versaoSessao) {
		return ContextoDoCliente.naCamadaDaEquipe(
				() -> jdbc.sql("SELECT senha_hash FROM equipe.membro WHERE id = ? AND versao_sessao = ?").params(id, versaoSessao).query(String.class)
						.optional());
	}

	public void registrarLogin(long id) {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("UPDATE equipe.membro SET ultimo_login_em = ? WHERE id = ?").params(agora(), id).update());
	}

	/** A troca da própria senha, só se a sessão ainda é a atual (uma redefinição no meio ganha). */
	public boolean trocarSenha(long id, long versaoDaSessao, String senhaHash) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("UPDATE equipe.membro SET senha_hash = ?, trocar_senha = FALSE, "
				+ "versao_sessao = versao_sessao + 1, atualizado_em = ? WHERE id = ? AND ativo AND versao_sessao = ?")
				.params(senhaHash, agora(), id, versaoDaSessao)
				.update() > 0);
	}

	/** O dono da instalação, só se ainda não existe um (o índice único parcial decide a corrida entre duas subidas). Devolve se criou. */
	public boolean criarDono(String login, String nome, String senhaHash) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) "
						+ "VALUES (?, ?, ?, 'dono', FALSE, ?, ?) ON CONFLICT DO NOTHING").params(login, nome, senhaHash, agora(), agora()).update() > 0);
	}

	/** Membro {@code equipe}, com a senha provisória (troca no primeiro acesso). {@code DuplicateKeyException} se o login já existe em qualquer das duas camadas. */
	public long criarMembro(String login, String nome, String senhaHash) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) "
						+ "VALUES (?, ?, ?, 'equipe', TRUE, ?, ?) RETURNING id").params(login, nome, senhaHash, agora(), agora()).query(Long.class).single());
	}

	/** Redefine a senha (a da recuperação): derruba as sessões abertas. Falso se o login não existe. */
	public boolean redefinirSenha(String login, String senhaHash) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("UPDATE equipe.membro SET senha_hash = ?, versao_sessao = versao_sessao + 1, atualizado_em = ? "
						+ "WHERE login = ?").params(senhaHash, agora(), login).update() > 0);
	}

	/** Liga o membro (e derruba as sessões que ele tinha). Falso se o login não existe. */
	public boolean reativar(String login) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("UPDATE equipe.membro SET ativo = TRUE, versao_sessao = versao_sessao + 1, atualizado_em = ? "
				+ "WHERE login = ?").params(agora(), login).update() > 0);
	}

	/** Uma linha da tela Pessoas: nunca o hash da senha. */
	public record LinhaDeMembro(long id, String login, String nome, String papel, boolean ativo, boolean trocarSenha, @Nullable String ultimoLoginEm) {
	}

	/** Todos os membros, ativos ou não, o dono primeiro (spec U5, U24). */
	public List<LinhaDeMembro> listar() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT id, login, nome, papel, ativo, trocar_senha, "
				+ "to_char(ultimo_login_em AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS ultimo FROM equipe.membro ORDER BY (papel = 'dono') DESC, ativo DESC, nome, id")
				.query((rs, i) -> new LinhaDeMembro(rs.getLong("id"), rs.getString("login"), rs.getString("nome"), rs.getString("papel"),
						rs.getBoolean("ativo"),
						rs.getBoolean("trocar_senha"), rs.getString("ultimo")))
				.list());
	}

	/** Liga ou desliga um membro {@code equipe} (nunca o dono) e derruba as sessões que ele tinha. Falso se não existe, é o dono ou já está assim. */
	public boolean mudarAtivo(long id, boolean ativo) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("UPDATE equipe.membro SET ativo = ?, versao_sessao = versao_sessao + 1, atualizado_em = ? "
				+ "WHERE id = ? AND papel = 'equipe' AND ativo <> ?").params(ativo, agora(), id, ativo).update() > 0);
	}

	/** A senha provisória de um membro {@code equipe} ativo: troca no próximo acesso e derruba as sessões abertas. */
	public boolean redefinirSenhaProvisoria(long id, String senhaHash) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("UPDATE equipe.membro SET senha_hash = ?, trocar_senha = TRUE, versao_sessao = versao_sessao + 1, "
						+ "atualizado_em = ? WHERE id = ? AND papel = 'equipe' AND ativo").params(senhaHash, agora(), id).update() > 0);
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.now(relogio);
	}
}
