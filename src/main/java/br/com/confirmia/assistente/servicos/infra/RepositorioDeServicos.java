package br.com.confirmia.assistente.servicos.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** A tabela servico (db.obter_servico e os INSERT/UPDATE/DELETE de rotas.py:1255-1303). */
@Component
public class RepositorioDeServicos {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final RowMapper<Servico> MAPEADOR = (rs, i) -> new Servico(rs.getLong("id"), rs.getString("nome"),
			rs.getString("webhook_url"), rs.getString("headers_json"), rs.getBoolean("ativo"), rs.getString("criado_em"),
			rs.getBoolean("permite_rede_interna"));

	public record Servico(long id, String nome, String webhookUrl, String headersJson, boolean ativo, String criadoEm,
			boolean permiteRedeInterna) {
	}

	/** O nome já existe (a UNIQUE do banco). */
	public static final class NomeRepetido extends RuntimeException {

		public NomeRepetido(Throwable causa) {
			super(causa);
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDeServicos(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public List<Servico> listar() {
		return jdbc.sql("SELECT * FROM servico ORDER BY id").query(MAPEADOR).list();
	}

	public Optional<Servico> achar(long id) {
		return jdbc.sql("SELECT * FROM servico WHERE id = ?").param(id).query(MAPEADOR).optional();
	}

	public long inserir(String nome, String url, String headersJson, boolean ativo, boolean permite) {
		try {
			jdbc.sql("INSERT INTO servico (nome, webhook_url, headers_json, ativo, criado_em, permite_rede_interna) "
					+ "VALUES (?, ?, ?, ?, ?, ?)")
					.params(nome, url, headersJson, ativo, LocalDateTime.now(relogio).format(SEGUNDOS), permite)
					.update();
		}
		catch (DataAccessException e) {
			throw repetido(e);
		}
		return jdbc.sql("SELECT id FROM servico WHERE nome = ?").param(nome).query(Long.class).single();
	}

	public void atualizar(long id, String nome, String url, String headersJson, boolean ativo, boolean permite) {
		try {
			jdbc.sql("UPDATE servico SET nome = ?, webhook_url = ?, headers_json = ?, ativo = ?, permite_rede_interna = ? "
					+ "WHERE id = ?")
					.params(nome, url, headersJson, ativo, permite, id)
					.update();
		}
		catch (DataAccessException e) {
			throw repetido(e);
		}
	}

	public void excluir(long id) {
		jdbc.sql("DELETE FROM servico WHERE id = ?").param(id).update();
	}

	private static RuntimeException repetido(DataAccessException e) {
		if (e instanceof DataIntegrityViolationException) {
			return new NomeRepetido(e);
		}
		for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
			String m = t.getMessage();
			if (m != null && m.toUpperCase().contains("CONSTRAINT")) {
				return new NomeRepetido(e);
			}
		}
		return e;
	}
}
