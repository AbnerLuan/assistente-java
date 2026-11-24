package br.com.confirmia.assistente.auditoria.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import br.com.confirmia.assistente.auditoria.Auditoria;
import br.com.confirmia.assistente.auditoria.ItemDeAuditoria;
import br.com.confirmia.assistente.auditoria.PaginaDeAuditoria;

/** A leitura de {@code painel_auditoria} (a gravação está em {@link Auditoria}): filtros por usuário e por dia, as mais novas primeiro. */
@Component
public class RepositorioDeAuditoria {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;

	public RepositorioDeAuditoria(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * {@code usuario} é {@code "master"} (linhas sem usuário), um id ou {@code null}; {@code inicio} e {@code fim} são os dias (hora local)
	 * inclusive; {@code antesDe} pagina por id.
	 */
	public PaginaDeAuditoria listar(@Nullable String usuario, @Nullable LocalDate inicio, @Nullable LocalDate fim, @Nullable Long antesDe,
			long limite) {
		var filtros = new ArrayList<String>();
		var parametros = new ArrayList<Object>();
		if ("master".equals(usuario)) {
			filtros.add("usuario_id IS NULL");
		}
		else if (usuario != null) {
			filtros.add("usuario_id = ?");
			parametros.add(Long.parseLong(usuario));
		}
		if (inicio != null) {
			filtros.add("criado_em >= ?");
			parametros.add(inicio.toString());
		}
		// 9999-12-31 não tem dia seguinte: é o mesmo que sem fim
		if (fim != null && fim.isBefore(LocalDate.of(9999, 12, 31))) {
			filtros.add("criado_em < ?");
			parametros.add(fim.plusDays(1).toString());
		}
		if (antesDe != null) {
			filtros.add("id < ?");
			parametros.add(antesDe);
		}
		parametros.add(limite);
		String onde = filtros.isEmpty() ? "" : " WHERE " + String.join(" AND ", filtros);
		List<ItemDeAuditoria> itens = jdbc
				.sql("SELECT id, usuario_id, login, metodo, rota, alvo, status, criado_em FROM painel_auditoria" + onde
						+ " ORDER BY id DESC LIMIT ?")
				.params(parametros).query(RepositorioDeAuditoria::item).list();
		return new PaginaDeAuditoria(itens, itens.size() == limite ? itens.getLast().id() : null);
	}

	private static ItemDeAuditoria item(ResultSet rs, int linha) throws SQLException {
		long usuarioId = rs.getLong("usuario_id");
		Long usuario = rs.wasNull() ? null : usuarioId;
		String alvo = rs.getString("alvo");
		JsonNode alvoLido = alvo == null || alvo.isEmpty() ? null : JSON.readTree(alvo);
		return new ItemDeAuditoria(rs.getLong("id"), usuario, rs.getString("login"), rs.getString("metodo"), rs.getString("rota"),
				alvoLido, rs.getInt("status"), rs.getString("criado_em"));
	}
}
