package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O SQL do pré-cadastro, dos códigos de uso único e das funções que os consomem ({@code equipe.cadastro}, {@code equipe.codigo}, {@code equipe.verificar_cadastro},
 * {@code equipe.redefinir_senha}; spec C, C2, D2, D5, D6 e D22). Tudo roda na camada da equipe (quem chama abre {@code naCamadaDaEquipe}); o token nunca chega aqui, só o hash.
 */
@Component
class RepositorioDeCadastro {

	/** O que a verificação criou. */
	record Verificado(long clienteId, long usuarioId) {
	}

	/** De quem é um código de redefinição ou convite ainda válido. */
	record AlvoDoCodigo(long clienteId, long usuarioId) {
	}

	private final JdbcClient jdbc;

	RepositorioDeCadastro(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	static String momento(OffsetDateTime instante) {
		return instante.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	long inserirCadastro(String nome, String email, String aceitesJson, @Nullable String ip, @Nullable String agente,
			OffsetDateTime criadoEm) {
		return jdbc
				.sql("INSERT INTO equipe.cadastro (nome, email, aceites, ip, agente, criado_em) VALUES (?, ?, ?::jsonb, ?, ?, ?) RETURNING id")
				.params(java.util.Arrays.asList(nome, email, aceitesJson, ip, agente, criadoEm)).query(Long.class).single();
	}

	/** Um e-mail tem no máximo um pré-cadastro não verificado: o novo substitui o anterior (os códigos dele vão junto, por cascata). */
	void apagarNaoVerificadosDoEmail(String email) {
		jdbc.sql("DELETE FROM equipe.cadastro WHERE email = ? AND verificado_em IS NULL").param(email).update();
	}

	void apagarCadastro(long id) {
		jdbc.sql("DELETE FROM equipe.cadastro WHERE id = ?").param(id).update();
	}

	/** O pré-cadastro mais novo deste e-mail ainda não verificado e criado depois de {@code desde}. */
	Optional<PreCadastroPendente> pendenteDoEmail(String email, OffsetDateTime desde) {
		return jdbc.sql("SELECT id, nome FROM equipe.cadastro WHERE email = ? AND verificado_em IS NULL AND criado_em > ? ORDER BY id DESC LIMIT 1")
				.params(email, desde).query((rs, i) -> new PreCadastroPendente(rs.getLong("id"), rs.getString("nome"))).optional();
	}

	record PreCadastroPendente(long id, String nome) {
	}

	long inserirCodigo(String tipo, String hash, @Nullable Long cadastroId, @Nullable Long clienteId, @Nullable Long usuarioId, OffsetDateTime expiraEm,
			OffsetDateTime criadoEm) {
		return jdbc.sql(
				"INSERT INTO equipe.codigo (tipo, hash, cadastro_id, cliente_id, usuario_id, expira_em, criado_em) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(java.util.Arrays.asList(tipo, hash, cadastroId, clienteId, usuarioId, expiraEm, criadoEm)).query(Long.class).single();
	}

	/** O e-mail do pré-cadastro de um código de verificação que ainda vale (existe, não foi usado, não venceu): confere-se antes do scrypt da senha e da regra "senha diferente do login". */
	Optional<String> emailDaVerificacaoValida(String hash, OffsetDateTime agora) {
		return jdbc.sql("SELECT c.email FROM equipe.codigo k JOIN equipe.cadastro c ON c.id = k.cadastro_id "
				+ "WHERE k.hash = ? AND k.tipo = 'verificacao' AND k.usado_em IS NULL AND k.expira_em > ? AND c.verificado_em IS NULL").params(hash, agora)
				.query(String.class).optional();
	}

	/** O novo link invalida o anterior (D5): os códigos de verificação ainda não usados do pré-cadastro saem. */
	void apagarCodigosNaoUsadosDoCadastro(long cadastroId) {
		jdbc.sql("DELETE FROM equipe.codigo WHERE cadastro_id = ? AND usado_em IS NULL").param(cadastroId).update();
	}

	/** O link novo de redefinição invalida os anteriores do mesmo usuário. */
	void apagarRedefinicoesNaoUsadasDoUsuario(long clienteId, long usuarioId) {
		jdbc.sql("DELETE FROM equipe.codigo WHERE tipo = 'redefinicao' AND cliente_id = ? AND usuario_id = ? AND usado_em IS NULL").params(clienteId, usuarioId)
				.update();
	}

	void apagarCodigo(long id) {
		jdbc.sql("DELETE FROM equipe.codigo WHERE id = ?").param(id).update();
	}

	/** A verificação atômica (V17): ver {@code equipe.verificar_cadastro}. Vazio se o código não vale. */
	Optional<Verificado> verificar(String hash, String senhaHash, OffsetDateTime agora, String nicho) {
		return jdbc.sql("SELECT r_cliente, r_usuario FROM equipe.verificar_cadastro(?, ?, ?, ?)").params(hash, senhaHash, momento(agora), nicho)
				.query((rs, i) -> new Verificado(rs.getLong("r_cliente"), rs.getLong("r_usuario"))).optional();
	}

	/** A redefinição atômica (V17): ver {@code equipe.redefinir_senha}. Verdadeiro se o código valia e a senha foi trocada. */
	boolean redefinir(String hash, String senhaHash, OffsetDateTime agora) {
		return jdbc.sql("SELECT r_usuario FROM equipe.redefinir_senha(?, ?, ?)").params(hash, senhaHash, momento(agora)).query(Long.class).optional()
				.isPresent();
	}

	/** O dono de um código de redefinição ou convite ainda válido, sem consumi-lo (para conferir a regra da senha antes). */
	Optional<AlvoDoCodigo> alvoDoCodigo(String hash, OffsetDateTime agora) {
		return jdbc.sql(
				"SELECT cliente_id, usuario_id FROM equipe.codigo WHERE hash = ? AND tipo IN ('redefinicao', 'convite') AND usado_em IS NULL AND expira_em > ?")
				.params(hash, agora).query((rs, i) -> new AlvoDoCodigo(rs.getLong("cliente_id"), rs.getLong("usuario_id"))).optional();
	}

	/** O cliente e o usuário da identidade de e-mail verificada (D4, D6): vazio se não há. Roda no cliente (a identidade é uma tabela de negócio). */
	Optional<Long> usuarioDoEmailVerificado(String email) {
		return jdbc.sql("SELECT usuario_id FROM identidade_do_usuario WHERE tipo = 'email' AND valor = ? AND verificado_em IS NOT NULL").param(email)
				.query(Long.class).optional();
	}

	/** O e-mail já é de uma conta (identidade verificada, login de usuário de qualquer cliente ou de membro da equipe)? Atravessa o RLS pelas funções do resolvedor. */
	boolean emailTemConta(String email) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT cliente_da_identidade('email', ?) IS NOT NULL OR cliente_do_login(?) IS NOT NULL OR login_da_equipe(?)")
				.params(email, email, email).query(Boolean.class).single());
	}

	/** O cliente da identidade de e-mail (função do resolvedor), ou vazio. */
	Optional<Long> clienteDaIdentidade(String email) {
		var linhas = jdbc.sql("SELECT cliente_da_identidade('email', ?)").param(email).query(Long.class).list();
		return linhas.isEmpty() ? Optional.empty() : Optional.ofNullable(linhas.getFirst());
	}

	String loginDoUsuario(long usuarioId) {
		return jdbc.sql("SELECT login FROM painel_usuario WHERE id = ?").param(usuarioId).query(String.class).single();
	}

	// --- expurgo (D19) ---

	int apagarCadastrosVencidos(OffsetDateTime agora) {
		return jdbc.sql("DELETE FROM equipe.cadastro WHERE (verificado_em IS NULL AND criado_em < ?) OR (verificado_em IS NOT NULL AND verificado_em < ?)")
				.params(agora.minusHours(48), agora.minusDays(7)).update();
	}

	int apagarCodigosVelhos(OffsetDateTime agora) {
		return jdbc.sql("DELETE FROM equipe.codigo WHERE coalesce(usado_em, expira_em) < ?").param(agora.minusDays(7)).update();
	}

	int apagarTentativasVelhas(OffsetDateTime agora) {
		return jdbc.sql("DELETE FROM equipe.tentativa WHERE (tipo NOT IN ('email_enviado', 'aviso') AND criado_em < ?) OR criado_em < ?")
				.params(agora.minusHours(24), agora.minusDays(35)).update();
	}
}
