package br.com.confirmia.assistente.cliente;

import java.sql.Types;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O banco da equipe da clínica (spec P, P4): {@code painel_usuario} e {@code painel_permissao} do cliente do pedido. O RLS filtra as duas tabelas, então um id de outro cliente
 * nunca aparece (o chamador responde 404). O hash da senha só entra, nunca sai.
 */
@Component
@NoPerfilAtendimento
class RepositorioDaEquipeDaClinica {

	/** Uma linha de {@code painel_usuario} sem o hash da senha. */
	record Usuario(long id, String nome, String login, boolean ativo, @Nullable String ultimoLoginEm) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	RepositorioDaEquipeDaClinica(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	List<Usuario> listar() {
		return jdbc.sql("SELECT id, nome, login, ativo, ultimo_login_em FROM painel_usuario ORDER BY ativo DESC, lower(nome), id")
				.query(RepositorioDaEquipeDaClinica::usuario).list();
	}

	Optional<Usuario> obter(long id) {
		return jdbc.sql("SELECT id, nome, login, ativo, ultimo_login_em FROM painel_usuario WHERE id = ?").param(id)
				.query(RepositorioDaEquipeDaClinica::usuario)
				.optional();
	}

	private static Usuario usuario(java.sql.ResultSet rs, int linha) throws java.sql.SQLException {
		return new Usuario(rs.getLong("id"), rs.getString("nome"), rs.getString("login"), rs.getBoolean("ativo"), rs.getString("ultimo_login_em"));
	}

	/** As permissões gravadas do usuário (a leitura que vale é a de {@code Permissoes.efetivas}; esta é para a troca da grade). */
	Map<String, String> grade(long usuarioId) {
		var mapa = new LinkedHashMap<String, String>();
		jdbc.sql("SELECT funcao, nivel FROM painel_permissao WHERE usuario_id = ? ORDER BY funcao").param(usuarioId)
				.query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)}).list().forEach(par -> mapa.put(par[0], par[1]));
		return mapa;
	}

	/** Serializa os pedidos da equipe do mesmo cliente (limite, último responsável) até o fim da transação. */
	void travarEquipe() {
		long cliente = ContextoDoCliente.exigir().valor();
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('equipe_da_clinica'), ?::int)").param(cliente).query(Object.class).optional();
	}

	int ativos() {
		return jdbc.sql("SELECT count(*) FROM painel_usuario WHERE ativo").query(Integer.class).single();
	}

	/** Quantos usuários ativos são responsáveis (a regra única de {@code Permissoes#ehResponsavel}: {@code atendimento_exclusao} editar), fora {@code exceto}. */
	int responsaveisAtivosAlemDe(long exceto) {
		return jdbc.sql("SELECT count(*) FROM painel_usuario u WHERE u.ativo AND u.id <> ? AND EXISTS (SELECT 1 FROM painel_permissao p "
				+ "WHERE p.usuario_id = u.id AND p.funcao = 'atendimento_exclusao' AND p.nivel = 'editar')").param(exceto).query(Integer.class).single();
	}

	/** O login é de um usuário de qualquer cliente ou de um membro da equipe? As duas perguntas atravessam o RLS por função do resolvedor. */
	boolean loginEmUso(String login) {
		return jdbc.sql("SELECT cliente_do_login(?) IS NOT NULL OR login_da_equipe(?)").params(login, login).query(Boolean.class).single();
	}

	/** O login é de alguém da equipe deste cliente? O RLS esconde os outros clientes, então a resposta é só sobre quem o responsável já vê na lista. */
	boolean loginNestaEquipe(String login) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM painel_usuario WHERE login = ?)").param(login).query(Boolean.class).single();
	}

	/** O e-mail já é uma conta (login de qualquer cliente, membro da equipe da operação ou identidade de e-mail de alguém)? Nunca se revela qual (spec E, D6). */
	boolean emailTemConta(String email) {
		return jdbc.sql("SELECT cliente_do_login(?) IS NOT NULL OR login_da_equipe(?) OR cliente_da_identidade('email', ?) IS NOT NULL")
				.params(email, email, email).query(Boolean.class).single();
	}

	/** Apaga o usuário (e, em cascata, a grade e a identidade): só o convite pendente cancelado, que nunca entrou. */
	void apagarUsuario(long id) {
		jdbc.sql("DELETE FROM painel_usuario WHERE id = ?").param(id).update();
	}

	/** Cria o usuário (ativo, com troca de senha obrigatória) e a grade; 0 se o login foi tomado no meio. Chame dentro da transação. */
	long criar(String login, String nome, String senhaHash, Map<String, String> grade) {
		var agora = OffsetDateTime.now(relogio);
		Long id = jdbc
				.sql("INSERT INTO painel_usuario (login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) VALUES (?, ?, ?, TRUE, TRUE, ?, ?) "
						+ "ON CONFLICT(login) DO NOTHING RETURNING id")
				.params(login, nome, senhaHash, agora, agora).query(Long.class).optional().orElse(null);
		if (id == null) {
			return 0L;
		}
		gravarGrade(id, grade);
		return id;
	}

	/** Atualiza o nome e o ativo (nulo = não muda); desativar derruba as sessões abertas ({@code versao_sessao}). */
	void atualizar(long id, @Nullable String nome, @Nullable Boolean ativo, boolean derrubarSessao) {
		jdbc.sql("UPDATE painel_usuario SET nome = coalesce(?, nome), ativo = coalesce(?, ativo), atualizado_em = ?, "
				+ "versao_sessao = versao_sessao + CASE WHEN ? THEN 1 ELSE 0 END WHERE id = ?")
				.param(1, nome, Types.VARCHAR).param(2, ativo, Types.BOOLEAN).param(3, OffsetDateTime.now(relogio)).param(4, derrubarSessao).param(5, id)
				.update();
	}

	/** Troca a grade inteira. Chame dentro da transação. */
	void gravarGrade(long id, Map<String, String> grade) {
		jdbc.sql("DELETE FROM painel_permissao WHERE usuario_id = ?").param(id).update();
		grade.forEach(
				(funcao, nivel) -> jdbc.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?)").params(id, funcao, nivel).update());
	}

	/** Senha temporária: troca no próximo login e derruba as sessões abertas. Falso se o usuário sumiu. */
	boolean redefinirSenha(long id, String senhaHash) {
		return jdbc.sql("UPDATE painel_usuario SET senha_hash = ?, trocar_senha = TRUE, versao_sessao = versao_sessao + 1, atualizado_em = ? WHERE id = ?")
				.params(senhaHash, OffsetDateTime.now(relogio), id).update() > 0;
	}
}
