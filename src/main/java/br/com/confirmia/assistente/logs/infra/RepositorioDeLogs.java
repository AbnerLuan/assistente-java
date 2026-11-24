package br.com.confirmia.assistente.logs.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** O expurgo do log_servidor (registro_logs.expurgar, spec 18b D7): apaga o que passou de 7 dias, em lotes de 5000. */
@Component
public class RepositorioDeLogs {

	private static final int DIAS_RETENCAO = 7;
	private static final int LOTE = 5000;
	private static final DateTimeFormatter MILISSEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDeLogs(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Apaga os registros com mais de 7 dias (pelo Clock) e devolve quantos. */
	public int expurgar() {
		String limite = LocalDateTime.now(relogio).minusDays(DIAS_RETENCAO).format(MILISSEGUNDOS);
		int apagados = 0;
		int feitos;
		do {
			feitos = jdbc.sql("DELETE FROM log_servidor WHERE id IN (SELECT id FROM log_servidor WHERE criado_em < ? ORDER BY id LIMIT "
					+ LOTE + ")").param(limite).update();
			apagados += feitos;
		}
		while (feitos >= LOTE);
		return apagados;
	}
}
