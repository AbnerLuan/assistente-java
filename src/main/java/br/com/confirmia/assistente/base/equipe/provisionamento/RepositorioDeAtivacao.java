package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * {@code equipe.ativacao} e as funções que criam o cliente e mudam a situação dele (spec C, D22): tudo roda na camada da equipe
 * ({@link ContextoDoCliente#naCamadaDaEquipe}); fora dela as funções devolvem {@code NULL}/{@code false} e a tabela não responde.
 */
@Component
class RepositorioDeAtivacao {

	/** O que a equipe guarda do cliente. */
	record Ativacao(long clienteId, long responsavelUsuarioId, String nicho, String origem) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	RepositorioDeAtivacao(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Cria o cliente {@code pendente}; falha se a camada não está aberta (a função devolve NULL). */
	long criarCliente(String nome) {
		Long id = jdbc.sql("SELECT equipe.criar_cliente(?)").param(nome).query(Long.class).single();
		if (id == null) {
			throw new IllegalStateException("A criação do cliente só roda na camada da equipe");
		}
		return id;
	}

	/** Os ids que a criação completa devolve. */
	record Criado(long clienteId, long usuarioId) {
	}

	/** A criação inteira numa chamada só (V14): ver {@code equipe.criar_cliente_completo}. {@code grade} é um JSON {@code {"funcao":"nivel"}}. */
	Criado criarCompleto(String nome, String nicho, String login, String nomeDoResponsavel, String senhaHash, String momento, long membroId,
			String loginDoMembro,
			String grade) {
		return jdbc.sql("SELECT cliente_id, usuario_id FROM equipe.criar_cliente_completo(?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)")
				.params(nome, nicho, login, nomeDoResponsavel, senhaHash, momento, membroId, loginDoMembro, grade)
				.query((rs, i) -> new Criado(rs.getLong("cliente_id"), rs.getLong("usuario_id"))).optional()
				.orElseThrow(() -> new IllegalStateException("A criação do cliente só roda na camada da equipe"));
	}

	/** {@code pendente -> ativo} ou {@code pendente -> encerrado}; falso se o cliente não está pendente. */
	boolean mudarSituacao(long clienteId, String de, String para) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT equipe.mudar_situacao_do_cliente(?, ?, ?)").params(clienteId, de, para).query(Boolean.class).single());
	}

	void inserir(long clienteId, long responsavelUsuarioId, String nicho, String origem, long criadoPor) {
		jdbc.sql("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_por, criado_em) VALUES (?, ?, ?, ?, ?, ?)")
				.params(clienteId, responsavelUsuarioId, nicho, origem, criadoPor, OffsetDateTime.now(relogio)).update();
	}

	Optional<Ativacao> porCliente(long clienteId) {
		return jdbc.sql("SELECT cliente_id, responsavel_usuario_id, nicho, origem FROM equipe.ativacao WHERE cliente_id = ?").param(clienteId)
				.query((rs, i) -> new Ativacao(rs.getLong("cliente_id"), rs.getLong("responsavel_usuario_id"), rs.getString("nicho"), rs.getString("origem")))
				.optional();
	}

	/** A liberação atômica (V14): ver {@code equipe.liberar_cliente}. Falso, sem gravar nada, se o cliente não está pendente ou a ativação já foi decidida. */
	boolean liberar(long clienteId, long membroId, String loginDoMembro, String momento, String grade) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT equipe.liberar_cliente(?, ?, ?, ?, ?::jsonb)").params(clienteId, membroId, loginDoMembro, momento, grade)
				.query(Boolean.class).single());
	}

	/** A aprovação atômica (V22): a liberação da C1 e a conta de cobrança com a razão social e o documento do formulário. Falso, sem gravar nada, se o cliente não está pendente. */
	boolean aprovar(long clienteId, long membroId, String loginDoMembro, String momento, String grade, String razaoSocial, String documento,
			String emailDeCobranca) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT equipe.aprovar_cliente(?, ?, ?, ?, ?::jsonb, ?, ?, ?)")
				.params(clienteId, membroId, loginDoMembro, momento, grade, razaoSocial, documento, emailDeCobranca).query(Boolean.class).single());
	}

	/** O nome da clínica do formulário vira o nome do cliente aprovado por autocadastro (V32, spec Q1). Falso se o cliente é da equipe, não está ativo ou o nome vem vazio. */
	boolean nomearPelaClinica(long clienteId, String nomeDaClinica) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT equipe.nomear_cliente_da_clinica(?, ?)").params(clienteId, nomeDaClinica).query(Boolean.class).single());
	}

	/** A recusa atômica (V22): situação {@code encerrado}, motivo só na ativação, auditoria no cliente. Falso, sem gravar nada, se o cliente não está pendente. */
	boolean recusar(long clienteId, String loginDoMembro, String momento, String motivo) {
		return Boolean.TRUE.equals(
				jdbc.sql("SELECT equipe.recusar_cliente(?, ?, ?, ?)").params(clienteId, loginDoMembro, momento, motivo).query(Boolean.class).single());
	}

	/** Quantos cadastros foram aprovados desde o momento (o "ritmo" da D10 e o aviso da D20). A função só devolve a contagem e vale em qualquer conexão. */
	int aprovadosDesde(OffsetDateTime desde) {
		Integer total = jdbc.sql("SELECT equipe.aprovados_desde(?)").param(desde).query(Integer.class).single();
		return total == null ? 0 : total;
	}

	/** O que a equipe guarda de uma ativação, para a fila e a ficha. */
	record Registro(long clienteId, long responsavelUsuarioId, String nicho, String origem, String criadoEm, @Nullable String aprovadoEm,
			@Nullable String recusadoEm, @Nullable String motivoDaRecusa, @Nullable String aprovadoPor) {
	}

	/** {@code aprovado_por_nome} é o nome do membro da equipe que aprovou (a coluna guarda só o id). */
	private static final String COLUNAS = "cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em, recusado_em, motivo_recusa, "
			+ "(SELECT m.nome FROM equipe.membro m WHERE m.id = equipe.ativacao.aprovado_por) AS aprovado_por_nome";

	private static Registro registro(ResultSet rs) throws SQLException {
		return new Registro(rs.getLong("cliente_id"), rs.getLong("responsavel_usuario_id"), rs.getString("nicho"), rs.getString("origem"),
				rs.getString("criado_em"), rs.getString("aprovado_em"), rs.getString("recusado_em"), rs.getString("motivo_recusa"),
				rs.getString("aprovado_por_nome"));
	}

	/** As ativações aprovadas desde o momento, as mais recentes primeiro: as mesmas que {@link #aprovadosDesde} conta (autocadastro). */
	List<Registro> aprovadasDesde(OffsetDateTime desde, int limite) {
		return jdbc.sql("SELECT " + COLUNAS
				+ " FROM equipe.ativacao WHERE origem = 'autocadastro' AND aprovado_em >= ? AND NOT conta_de_teste ORDER BY aprovado_em DESC, cliente_id DESC LIMIT ?")
				.params(desde, limite).query((rs, i) -> registro(rs)).list();
	}

	/** As ativações ainda sem decisão (nem aprovadas nem recusadas), do cadastro mais antigo ao mais novo. */
	List<Registro> semDecisao(int limite, int pular) {
		return jdbc
				.sql("SELECT " + COLUNAS
						+ " FROM equipe.ativacao WHERE aprovado_em IS NULL AND recusado_em IS NULL ORDER BY criado_em, cliente_id LIMIT ? OFFSET ?")
				.params(limite, pular).query((rs, i) -> registro(rs)).list();
	}

	/** Os clientes com ativação, menos o dado, que ainda têm dados (os apagados no expurgo não contam). */
	List<Long> idsComDadosExceto(long clienteId) {
		return jdbc.sql("SELECT cliente_id FROM equipe.ativacao WHERE cliente_id <> ? AND dados_apagados_em IS NULL ORDER BY cliente_id").param(clienteId)
				.query(Long.class).list();
	}

	Optional<Registro> registroDoCliente(long clienteId) {
		return jdbc.sql("SELECT " + COLUNAS + " FROM equipe.ativacao WHERE cliente_id = ?").param(clienteId).query((rs, i) -> registro(rs)).optional();
	}

	/** Os clientes recusados antes de {@code limite} cujo formulário e usuário ainda não foram apagados (D19). */
	List<Long> recusadosParaExpurgar(OffsetDateTime limite, int maximo) {
		return jdbc.sql("SELECT cliente_id FROM equipe.ativacao WHERE recusado_em < ? AND dados_apagados_em IS NULL ORDER BY recusado_em, cliente_id LIMIT ?")
				.params(limite, maximo).query(Long.class).list();
	}

	/** O nome do cliente recusado vira um marcador (V22); falso se o cliente não está encerrado com recusa. */
	boolean anonimizarClienteRecusado(long clienteId) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT equipe.anonimizar_cliente_recusado(?)").param(clienteId).query(Boolean.class).single());
	}

	/**
	 * O e-mail do usuário recusado sai do login da auditoria (V28): a aplicação não tem UPDATE em {@code painel_auditoria}, a função confere sozinha o cliente encerrado, o usuário
	 * dele e os 90 dias da recusa. Só na camada da equipe; falso se a condição não vale.
	 */
	boolean anonimizarLoginDaAuditoria(long clienteId, long usuarioId, OffsetDateTime agora) {
		return Boolean.TRUE
				.equals(jdbc.sql("SELECT equipe.anonimizar_login_da_auditoria(?, ?, ?)").params(clienteId, usuarioId, agora).query(Boolean.class).single());
	}

	void marcarDadosApagados(long clienteId, OffsetDateTime momento) {
		jdbc.sql("UPDATE equipe.ativacao SET dados_apagados_em = ? WHERE cliente_id = ?").params(momento, clienteId).update();
	}
}
