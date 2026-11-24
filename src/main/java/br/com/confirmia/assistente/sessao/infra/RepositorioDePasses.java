package br.com.confirmia.assistente.sessao.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * painel_passe_usado (db.py:750-768): o anti-replay do passe entre painéis. Só o {@code jti} vai para o banco, nunca o passe.
 * A tabela é da migração 0006 do Python; o Java não a cria.
 */
@Component
public class RepositorioDePasses {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	/** O passe vale 60 s: um dia guardado cobre com folga qualquer diferença de relógio. */
	private static final long DIAS_PASSE_USADO = 1;

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDePasses(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Verdadeiro se o jti nunca foi usado. Um INSERT só: dois pedidos com o mesmo passe não passam os dois. */
	public boolean registrarUsado(String jti) {
		return jdbc.sql("INSERT INTO painel_passe_usado (jti, usado_em) VALUES (?, ?) ON CONFLICT(jti) DO NOTHING")
				.param(jti)
				.param(LocalDateTime.now(relogio).format(SEGUNDOS))
				.update() > 0;
	}

	/** Apaga o que foi usado há mais de um dia; devolve as linhas apagadas. */
	public int expurgar() {
		String limite = LocalDateTime.now(relogio).minusDays(DIAS_PASSE_USADO).format(SEGUNDOS);
		return jdbc.sql("DELETE FROM painel_passe_usado WHERE usado_em < ?").param(limite).update();
	}
}
