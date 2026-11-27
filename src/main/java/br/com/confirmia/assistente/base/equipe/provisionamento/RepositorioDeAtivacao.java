package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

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
}
