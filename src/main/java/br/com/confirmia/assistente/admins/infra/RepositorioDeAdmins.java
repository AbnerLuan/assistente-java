package br.com.confirmia.assistente.admins.infra;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** A tabela {@code admin}: quem pode usar comandos em grupos. Global por desenho do schema (uma pessoa, sem número). */
@Component
public class RepositorioDeAdmins {

	public record Admin(String jid, String criadoEm) {
	}

	private final JdbcClient jdbc;

	public RepositorioDeAdmins(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Admin> listar() {
		return jdbc.sql("SELECT jid, criado_em FROM admin ORDER BY criado_em")
				.query((rs, n) -> new Admin(rs.getString("jid"), rs.getString("criado_em"))).list();
	}

	/** Idempotente: o jid que já existe fica como está (o criado_em antigo). */
	public void adicionar(String jid, String criadoEm) {
		jdbc.sql("INSERT INTO admin (jid, criado_em) VALUES (?, ?) ON CONFLICT DO NOTHING").params(jid, criadoEm).update();
	}

	public Optional<Admin> achar(String jid) {
		return jdbc.sql("SELECT jid, criado_em FROM admin WHERE jid = ?").param(jid)
				.query((rs, n) -> new Admin(rs.getString("jid"), rs.getString("criado_em"))).optional();
	}

	public boolean remover(String jid) {
		return jdbc.sql("DELETE FROM admin WHERE jid = ?").param(jid).update() > 0;
	}
}
