package br.com.confirmia.assistente.painel.infra;

import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Os contadores do {@code GET /api/status}: só leitura de {@code conversa} e {@code numero}. */
@Component
public class RepositorioDoStatus {

	public record Conversas(long total, long autorizadas, @Nullable String ultimaMensagemEm) {
	}

	public record Numeros(long ativos, long conectados) {
	}

	private final JdbcClient jdbc;

	public RepositorioDoStatus(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Conversas conversas() {
		return jdbc.sql("SELECT count(*) AS total, coalesce(sum(CASE WHEN autorizada THEN 1 ELSE 0 END), 0) AS autorizadas, "
				+ "max(ultima_mensagem_em) AS ultima FROM conversa")
				.query((rs, i) -> new Conversas(rs.getLong("total"), rs.getLong("autorizadas"), rs.getString("ultima"))).single();
	}

	public Numeros numeros() {
		return jdbc.sql("SELECT count(*) AS ativos, coalesce(sum(CASE WHEN status = 'conectado' THEN 1 ELSE 0 END), 0) AS conectados "
				+ "FROM numero WHERE ativo")
				.query((rs, i) -> new Numeros(rs.getLong("ativos"), rs.getLong("conectados"))).single();
	}

	/** A instância do número principal, se houver. */
	public Optional<String> instanciaDoPrincipal() {
		return jdbc.sql("SELECT instancia FROM numero WHERE principal").query(String.class).optional();
	}
}
