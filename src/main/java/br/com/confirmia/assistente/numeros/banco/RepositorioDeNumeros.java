package br.com.confirmia.assistente.numeros.banco;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Leitura e escrita de numero (JdbcClient, sem transação segurando a conexão). */
@Component
public class RepositorioDeNumeros {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private static final String SELECT_NUMERO = "SELECT n.id, n.instancia, n.apelido, n.telefone, n.bot_lid, "
			+ "n.status, n.status_em, n.principal, n.ativo, n.destino_padrao_tipo, n.destino_padrao_id, "
			+ "n.destino_padrao_modulo, (SELECT count(*) FROM conversa c WHERE c.numero_id = n.id) AS conversas "
			+ "FROM numero n";

	private static final RowMapper<Numero> MAPEADOR = (rs, i) -> {
		long destinoId = rs.getLong("destino_padrao_id");
		Long destinoIdOuNulo = rs.wasNull() ? null : destinoId;
		return new Numero(rs.getLong("id"), rs.getString("instancia"), rs.getString("apelido"),
				rs.getString("telefone"), rs.getString("bot_lid"), rs.getString("status"), rs.getString("status_em"),
				rs.getBoolean("principal"), rs.getBoolean("ativo"), rs.getString("destino_padrao_tipo"),
				destinoIdOuNulo, rs.getString("destino_padrao_modulo"), rs.getLong("conversas"));
	};

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDeNumeros(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** db.agora(): hora local, sem fuso, em segundos. */
	static String agora(Clock relogio) {
		return LocalDateTime.now(relogio).format(SEGUNDOS);
	}

	public List<Numero> listar() {
		return jdbc.sql(SELECT_NUMERO + " ORDER BY n.principal DESC, n.id").query(MAPEADOR).list();
	}

	public Optional<Numero> achar(long id) {
		return jdbc.sql(SELECT_NUMERO + " WHERE n.id = ?").param(id).query(MAPEADOR).optional();
	}

	public boolean instanciaExiste(String instancia) {
		return jdbc.sql("SELECT count(*) FROM numero WHERE instancia = ?").param(instancia)
				.query(Long.class).single() > 0;
	}

	/** Status desconhecido e status_em nulo (defaults do schema). destino null = sem destino padrão. */
	public long inserir(String instancia, String apelido, Destino destino) {
		try {
			jdbc.sql("INSERT INTO numero (instancia, apelido, destino_padrao_tipo, destino_padrao_id, "
					+ "destino_padrao_modulo, criado_em) VALUES (?, ?, ?, ?, ?, ?)")
					.param(instancia).param(apelido)
					.param(destino == null ? null : destino.tipo())
					.param(destino == null ? null : destino.id())
					.param(destino == null ? null : destino.modulo())
					.param(agora(relogio)).update();
		}
		catch (DataAccessException e) {
			if (violaConstraint(e)) {
				throw new InstanciaDuplicada(e);
			}
			throw e;
		}
		return jdbc.sql("SELECT id FROM numero WHERE instancia = ?").param(instancia).query(Long.class).single();
	}

	/** conectar-novo (numeros.py:507-514): já 'conectando', com status_em e criado_em do mesmo instante. */
	public long inserirConectando(String instancia, String apelido, Destino destino) {
		String momento = agora(relogio);
		try {
			jdbc.sql("INSERT INTO numero (instancia, apelido, status, status_em, destino_padrao_tipo, destino_padrao_id, "
					+ "destino_padrao_modulo, criado_em) VALUES (?, ?, 'conectando', ?, ?, ?, ?, ?)")
					.param(instancia).param(apelido).param(momento)
					.param(destino == null ? null : destino.tipo())
					.param(destino == null ? null : destino.id())
					.param(destino == null ? null : destino.modulo())
					.param(momento).update();
		}
		catch (DataAccessException e) {
			if (violaConstraint(e)) {
				throw new InstanciaDuplicada(e);
			}
			throw e;
		}
		return jdbc.sql("SELECT id FROM numero WHERE instancia = ?").param(instancia).query(Long.class).single();
	}

	/** Muda só os campos enviados. */
	public void atualizar(long id, AtualizacaoDeNumero a) {
		List<String> atribuicoes = new ArrayList<>();
		List<Object> valores = new ArrayList<>();
		if (a.apelido().enviado()) {
			atribuicoes.add("apelido = ?");
			valores.add(a.apelido().valor());
		}
		if (a.ativo().enviado()) {
			atribuicoes.add("ativo = ?");
			valores.add(Boolean.TRUE.equals(a.ativo().valor()));
		}
		if (a.botLid().enviado()) {
			atribuicoes.add("bot_lid = ?");
			valores.add(a.botLid().valor());
		}
		if (a.destino().enviado()) {
			Destino d = a.destino().valor();
			atribuicoes.add("destino_padrao_tipo = ?");
			valores.add(d == null ? null : d.tipo());
			atribuicoes.add("destino_padrao_id = ?");
			valores.add(d == null ? null : d.id());
			atribuicoes.add("destino_padrao_modulo = ?");
			valores.add(d == null ? null : d.modulo());
		}
		if (atribuicoes.isEmpty()) {
			return;
		}
		// Nomes das colunas vêm do código acima, nunca do usuário
		var sql = jdbc.sql("UPDATE numero SET " + String.join(", ", atribuicoes) + " WHERE id = ?");
		for (Object v : valores) {
			sql = sql.param(v);
		}
		sql.param(id).update();
	}

	/**
	 * db.atualizar_status_numero: telefone e LID só quando vierem (coalesce); status_em só renova ao cruzar a
	 * fronteira conectado/não conectado ou se era nulo.
	 */
	public void atualizarStatus(long id, String status, @Nullable String telefone, @Nullable String botLid) {
		jdbc.sql("UPDATE numero SET "
				+ "status_em = CASE WHEN status_em IS NOT NULL AND (status = 'conectado') = (? = 'conectado') "
				+ "THEN status_em ELSE ? END, "
				+ "status = ?, telefone = coalesce(?, telefone), bot_lid = coalesce(?, bot_lid) WHERE id = ?")
				.param(status).param(agora(relogio)).param(status).param(telefone).param(botLid).param(id).update();
	}

	/** DELETE; a FK de conversa recusando vira NumeroComConversas. */
	public void excluir(long id) {
		try {
			jdbc.sql("DELETE FROM numero WHERE id = ?").param(id).update();
		}
		catch (DataAccessException e) {
			if (violaConstraint(e)) {
				throw new NumeroComConversas(e);
			}
			throw e;
		}
	}

	/**
	 * Spec P1: o DELETE de quem desiste do número, só se ele continua sem nenhum sinal de ter conectado (não é o principal, não está conectado, sem telefone nem LID): se a conexão
	 * aconteceu entre a conferência e aqui, a condição não casa e nada é apagado. {@code false} = nenhuma linha saiu. A FK de conversa recusando vira NumeroComConversas.
	 */
	public boolean excluirSeNuncaConectou(long id) {
		try {
			return jdbc.sql("DELETE FROM numero WHERE id = ? AND NOT principal AND status <> 'conectado' AND telefone IS NULL AND bot_lid IS NULL").param(id)
					.update() > 0;
		}
		catch (DataAccessException e) {
			if (violaConstraint(e)) {
				throw new NumeroComConversas(e);
			}
			throw e;
		}
	}

	private static boolean violaConstraint(DataAccessException e) {
		if (e instanceof DataIntegrityViolationException) {
			return true;
		}
		for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
			String m = t.getMessage();
			if (m != null && m.toUpperCase().contains("CONSTRAINT")) {
				return true;
			}
		}
		return false;
	}
}
