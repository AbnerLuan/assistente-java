package br.com.confirmia.assistente.agentes.infra;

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

/** A tabela agente (db.obter_agente e os INSERT/UPDATE/DELETE de rotas.py:1100-1180). */
@Component
public class RepositorioDeAgentes {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final RowMapper<Agente> MAPEADOR = (rs, i) -> new Agente(rs.getLong("id"), rs.getString("nome"),
			rs.getString("system_prompt"), rs.getString("modelo"), rs.getString("ferramentas_json"), rs.getBoolean("ativo"),
			rs.getString("criado_em"), rs.getString("atualizado_em"));

	public record Agente(long id, String nome, String systemPrompt, String modelo, String ferramentasJson, boolean ativo,
			String criadoEm, String atualizadoEm) {
	}

	/** O nome já existe (a UNIQUE do banco). */
	public static final class NomeRepetido extends RuntimeException {

		public NomeRepetido(Throwable causa) {
			super(causa);
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDeAgentes(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** db.agora(): hora local, sem fuso, em segundos. */
	public String agora() {
		return LocalDateTime.now(relogio).format(SEGUNDOS);
	}

	public List<Agente> listar() {
		return jdbc.sql("SELECT * FROM agente ORDER BY id").query(MAPEADOR).list();
	}

	public Optional<Agente> achar(long id) {
		return jdbc.sql("SELECT * FROM agente WHERE id = ?").param(id).query(MAPEADOR).optional();
	}

	public boolean nomeExiste(String nome) {
		return jdbc.sql("SELECT count(*) FROM agente WHERE nome = ?").param(nome).query(Long.class).single() > 0;
	}

	/** Devolve o id novo. */
	public long inserir(String nome, String prompt, String modelo, String ferramentasJson, boolean ativo) {
		String momento = agora();
		try {
			jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?)")
					.params(nome, prompt, modelo, ferramentasJson, ativo, momento, momento)
					.update();
		}
		catch (DataAccessException e) {
			throw repetido(e);
		}
		return jdbc.sql("SELECT id FROM agente WHERE nome = ?").param(nome).query(Long.class).single();
	}

	public void atualizar(long id, String nome, String prompt, String modelo, String ferramentasJson, boolean ativo) {
		try {
			jdbc.sql("UPDATE agente SET nome = ?, system_prompt = ?, modelo = ?, ferramentas_json = ?, ativo = ?, "
					+ "atualizado_em = ? WHERE id = ?")
					.params(nome, prompt, modelo, ferramentasJson, ativo, agora(), id)
					.update();
		}
		catch (DataAccessException e) {
			throw repetido(e);
		}
	}

	public void excluir(long id) {
		jdbc.sql("DELETE FROM agente WHERE id = ?").param(id).update();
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
