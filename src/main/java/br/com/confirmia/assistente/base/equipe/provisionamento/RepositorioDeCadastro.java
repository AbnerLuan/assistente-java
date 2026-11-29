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

	long inserirCadastro(String nome, String email, OffsetDateTime criadoEm) {
		return jdbc.sql("INSERT INTO equipe.cadastro (nome, email, criado_em) VALUES (?, ?, ?) RETURNING id").params(nome, email, criadoEm).query(Long.class)
				.single();
	}

	/** Um e-mail tem no máximo um pré-cadastro não verificado: o novo substitui o anterior (os códigos dele vão junto, por cascata). */
	void apagarNaoVerificadosDoEmail(String email) {
		jdbc.sql("DELETE FROM equipe.cadastro WHERE email = ? AND verificado_em IS NULL AND google_sub IS NULL").param(email).update();
	}

	void apagarCadastro(long id) {
		jdbc.sql("DELETE FROM equipe.cadastro WHERE id = ?").param(id).update();
	}

	/** O pré-cadastro mais novo deste e-mail ainda não verificado e criado depois de {@code desde}. */
	Optional<PreCadastroPendente> pendenteDoEmail(String email, OffsetDateTime desde) {
		return jdbc.sql(
				"SELECT id, nome FROM equipe.cadastro WHERE email = ? AND verificado_em IS NULL AND google_sub IS NULL AND criado_em > ? ORDER BY id DESC LIMIT 1")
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
	Optional<Verificado> verificar(String hash, String senhaHash, OffsetDateTime agora, String nicho, String aceitesJson, @Nullable String ip,
			@Nullable String agente) {
		return jdbc.sql("SELECT r_cliente, r_usuario FROM equipe.verificar_cadastro(?, ?, ?, ?, ?::jsonb, ?, ?)")
				.params(java.util.Arrays.asList(hash, senhaHash, momento(agora), nicho, aceitesJson, ip, agente))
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
		return clienteDaIdentidade("email", email);
	}

	/** O cliente de uma identidade ({@code email} ou {@code google}; função do resolvedor), ou vazio. */
	Optional<Long> clienteDaIdentidade(String tipo, String valor) {
		var linhas = jdbc.sql("SELECT cliente_da_identidade(?, ?)").params(tipo, valor).query(Long.class).list();
		return linhas.isEmpty() ? Optional.empty() : Optional.ofNullable(linhas.getFirst());
	}

	// --- entrar com Google (C4, D7) ---

	/** O que o código de troca do Google guarda: o pré-cadastro da identidade que o Google confirmou. */
	record CodigoDoGoogle(long codigoId, long cadastroId, String nome, String email, String sub, boolean emailAutoritativo) {

		@Override
		public String toString() {
			return "CodigoDoGoogle[]";
		}
	}

	/** O {@code state} deste fluxo foi usado: a linha tem o hash e nasce já usada; o {@code hash} é único, então o segundo uso do mesmo {@code state} dá {@code DuplicateKeyException}. */
	void marcarStateUsado(String hash, OffsetDateTime agora, OffsetDateTime expiraEm) {
		jdbc.sql("INSERT INTO equipe.codigo (tipo, hash, expira_em, usado_em, criado_em) VALUES ('google', ?, ?, ?, ?)").params(hash, expiraEm, agora, agora)
				.update();
	}

	/** O pré-cadastro da identidade do Google (nome, e-mail e {@code sub}); o e-mail já foi verificado pelo Google, mas só vira conta na troca do código. */
	long inserirCadastroDoGoogle(String nome, String email, String sub, OffsetDateTime criadoEm) {
		return jdbc.sql("INSERT INTO equipe.cadastro (nome, email, google_sub, criado_em) VALUES (?, ?, ?, ?) RETURNING id").params(nome, email, sub, criadoEm)
				.query(Long.class).single();
	}

	/** O código de troca ainda válido (do tipo {@code google}, com pré-cadastro, não usado e não vencido), sem consumi-lo. */
	Optional<CodigoDoGoogle> codigoDoGoogleValido(String hash, boolean autoritativo, OffsetDateTime agora) {
		return jdbc.sql(
				"SELECT k.id, c.id AS cadastro, c.nome, c.email, c.google_sub FROM equipe.codigo k JOIN equipe.cadastro c ON c.id = k.cadastro_id "
						+ "WHERE k.hash = ? AND k.tipo = 'google' AND k.usado_em IS NULL AND k.expira_em > ? AND c.google_sub IS NOT NULL")
				.params(hash, agora)
				.query((rs, i) -> new CodigoDoGoogle(rs.getLong("id"), rs.getLong("cadastro"), rs.getString("nome"), rs.getString("email"),
						rs.getString("google_sub"), autoritativo))
				.optional();
	}

	/** O código ainda não usado passa a valer até {@code novoFim} (o usuário novo lê os termos). */
	void estenderCodigo(long codigoId, OffsetDateTime agora, OffsetDateTime novoFim) {
		jdbc.sql("UPDATE equipe.codigo SET expira_em = ? WHERE id = ? AND usado_em IS NULL AND expira_em > ?").params(novoFim, codigoId, agora).update();
	}

	/** Consome o código: verdadeiro só para o primeiro que chega (o {@code UPDATE} condicionado a {@code usado_em IS NULL} é o uso único, mesmo entre duas instâncias). */
	boolean consumirCodigo(long codigoId, OffsetDateTime agora) {
		return jdbc.sql("UPDATE equipe.codigo SET usado_em = ? WHERE id = ? AND usado_em IS NULL AND expira_em > ?").params(agora, codigoId, agora).update()
				== 1;
	}

	/** O usuário de uma identidade, no cliente dela (a identidade é uma tabela de negócio). */
	Optional<Long> usuarioDaIdentidade(String tipo, String valor) {
		return jdbc.sql("SELECT usuario_id FROM identidade_do_usuario WHERE tipo = ? AND valor = ?").params(tipo, valor).query(Long.class).optional();
	}

	/** Liga o {@code sub} do Google ao usuário (identidade verificada). Um {@code sub} já ligado, ou um usuário que já tem outro Google, dá {@code DuplicateKeyException}. */
	void ligarGoogle(long usuarioId, String sub, OffsetDateTime agora) {
		jdbc.sql("INSERT INTO identidade_do_usuario (usuario_id, tipo, valor, verificado_em, criado_em) VALUES (?, 'google', ?, ?, ?)")
				.params(usuarioId, sub, agora, agora).update();
	}

	/** O que a sessão precisa do usuário (no cliente dele): se está ativo e a versão da sessão. */
	record UsuarioDaSessao(boolean ativo, long versaoSessao, String login) {
	}

	Optional<UsuarioDaSessao> usuarioDaSessao(long usuarioId) {
		return jdbc.sql("SELECT ativo, versao_sessao, login FROM painel_usuario WHERE id = ?").param(usuarioId)
				.query((rs, i) -> new UsuarioDaSessao(rs.getBoolean("ativo"), rs.getLong("versao_sessao"), rs.getString("login"))).optional();
	}

	/** A situação do cliente (função da V11, do resolvedor): {@code pendente}, {@code ativo}, {@code suspenso} ou {@code encerrado}. */
	Optional<String> situacaoDoCliente(long clienteId) {
		return jdbc.sql("SELECT situacao_do_cliente(?)").param(clienteId).query(String.class).optional();
	}

	String loginDoUsuario(long usuarioId) {
		return jdbc.sql("SELECT login FROM painel_usuario WHERE id = ?").param(usuarioId).query(String.class).single();
	}

	// --- expurgo (D19) ---

	int apagarCadastrosVencidos(OffsetDateTime agora) {
		return jdbc.sql("DELETE FROM equipe.cadastro WHERE (verificado_em IS NULL AND criado_em < ?) OR (verificado_em IS NOT NULL AND verificado_em < ?)")
				.params(agora.minusHours(48), agora.minusDays(7)).update();
	}

	/** Poupa o convite da Equipe ainda não usado (spec E, D8): vencido, ele segue "pendente" na lista até ser reenviado ou cancelado. */
	int apagarCodigosVelhos(OffsetDateTime agora) {
		return jdbc.sql("DELETE FROM equipe.codigo WHERE coalesce(usado_em, expira_em) < ? AND NOT (tipo = 'convite' AND usado_em IS NULL)")
				.param(agora.minusDays(7)).update();
	}

	// --- convite da Equipe (spec E): as funções da V31 valem na sessão do cliente (só os códigos convite dele); alvoDoConvite e o aceite, na camada da equipe ---

	/** Grava o convite de um usuário do cliente da conexão (função da V31). Nulo se o usuário não é do cliente. */
	@Nullable
	Long emitirConvite(String hash, long usuarioId, OffsetDateTime expiraEm, OffsetDateTime agora) {
		return jdbc.sql("SELECT equipe.emitir_convite(?, ?, ?, ?)").params(hash, usuarioId, momento(expiraEm), momento(agora)).query(Long.class).optional()
				.orElse(null);
	}

	/** Os convites não usados do cliente da conexão: usuário e o fim do prazo do mais novo (vencido também conta). */
	java.util.Map<Long, OffsetDateTime> convitesPendentes() {
		var mapa = new java.util.LinkedHashMap<Long, OffsetDateTime>();
		jdbc.sql("SELECT r_usuario, r_expira_em FROM equipe.convites_pendentes()").query((rs, i) -> {
			mapa.put(rs.getLong("r_usuario"), rs.getObject("r_expira_em", OffsetDateTime.class));
			return null;
		}).list();
		return mapa;
	}

	/** Apaga os convites não usados do usuário. */
	int apagarConvitesDoUsuario(long usuarioId) {
		return jdbc.sql("SELECT equipe.descartar_convites(?, NULL)").param(usuarioId).query(Integer.class).single();
	}

	/** Apaga os convites não usados do usuário anteriores a {@code codigoNovo}: dois reenvios ao mesmo tempo deixam o mais novo valendo. */
	int apagarConvitesAnterioresA(long usuarioId, long codigoNovo) {
		return jdbc.sql("SELECT equipe.descartar_convites(?, ?)").params(usuarioId, codigoNovo).query(Integer.class).single();
	}

	void apagarConvite(long codigoId) {
		jdbc.sql("SELECT equipe.descartar_convite(?)").param(codigoId).query(Integer.class).single();
	}

	/** O nome do cliente da conexão (o RLS mostra só a linha dele), para o texto do e-mail. */
	Optional<String> nomeDoClienteAtual() {
		return jdbc.sql("SELECT nome FROM public.cliente WHERE id = app_cliente_atual()").query(String.class).optional();
	}

	/** O dono de um convite ainda válido (e só convite: o link de redefinição não abre esta rota). */
	Optional<AlvoDoCodigo> alvoDoConvite(String hash, OffsetDateTime agora) {
		return jdbc.sql("SELECT cliente_id, usuario_id FROM equipe.codigo WHERE hash = ? AND tipo = 'convite' AND usado_em IS NULL AND expira_em > ?")
				.params(hash, agora).query((rs, i) -> new AlvoDoCodigo(rs.getLong("cliente_id"), rs.getLong("usuario_id"))).optional();
	}

	/** A pessoa provou o e-mail ao abrir o link: a identidade de e-mail passa a valer (o "esqueci a senha" a encontra). Roda no cliente. */
	void verificarIdentidadeDeEmail(long usuarioId, String email, OffsetDateTime agora) {
		jdbc.sql("INSERT INTO identidade_do_usuario (usuario_id, tipo, valor, verificado_em, criado_em) VALUES (?, 'email', ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(usuarioId, email, agora, agora).update();
	}

	void registrarEntrada(long usuarioId, OffsetDateTime agora) {
		jdbc.sql("UPDATE painel_usuario SET ultimo_login_em = ? WHERE id = ?").params(agora, usuarioId).update();
	}

	int apagarTentativasVelhas(OffsetDateTime agora) {
		return jdbc.sql("DELETE FROM equipe.tentativa WHERE (tipo NOT IN ('email_enviado', 'aviso') AND criado_em < ?) OR criado_em < ?")
				.params(agora.minusHours(24), agora.minusDays(35)).update();
	}
}
