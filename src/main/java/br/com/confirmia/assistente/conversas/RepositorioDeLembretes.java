package br.com.confirmia.assistente.conversas;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Os lembretes de uma conversa (as ferramentas de lembrete do cérebro e o disparo). Sempre presos ao {@code conversa_id}. */
@Component
public class RepositorioDeLembretes {

	private final JdbcClient jdbc;

	RepositorioDeLembretes(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long criarLembrete(long conversaId, String texto, String dispararEm) {
		return jdbc.sql("INSERT INTO lembrete (conversa_id, jid, texto, disparar_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?) RETURNING id")
				.params(conversaId, conversaId, texto, dispararEm).query(Long.class).single();
	}

	public record LembretePendente(long id, String texto, String dispararEm) {
	}

	public List<LembretePendente> lembretesPendentes(long conversaId) {
		return jdbc.sql("SELECT id, texto, disparar_em FROM lembrete WHERE conversa_id = ? AND disparado_em IS NULL "
				+ "AND NOT cancelado ORDER BY disparar_em").param(conversaId)
				.query((rs, i) -> new LembretePendente(rs.getLong("id"), rs.getString("texto"), rs.getString("disparar_em"))).list();
	}

	public boolean cancelarLembrete(long conversaId, long id) {
		return jdbc.sql("UPDATE lembrete SET cancelado = TRUE WHERE conversa_id = ? AND id = ? AND disparado_em IS NULL "
				+ "AND NOT cancelado").params(conversaId, id).update() > 0;
	}
}
