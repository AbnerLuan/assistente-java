package br.com.confirmia.assistente.nucleo;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** painel_auditoria: o criado_em é a hora local do processo, em segundos, como o db.agora() do Python. */
@Component
public class Auditoria {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final JdbcClient jdbc;
	private final Clock relogio;

	Auditoria(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public void registrar(Sessao sessao, String metodo, String rota, String alvo, int status) {
		jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)")
			.params(sessao.usuarioId(), sessao.login(), metodo, rota, alvo, status, agora(Duration.ZERO))
			.update();
	}

	/** Há alguma leitura (manual ou auto) auditada deste usuário (null = o dono) na janela até agora? */
	public boolean leituraRecente(Sessao sessao, String metodo, String rota, Duration janela) {
		// "IS ?" do SQLite: casa NULL com NULL (o dono) e valor com valor
		return jdbc.sql("SELECT 1 FROM painel_auditoria WHERE usuario_id IS ? AND rota = ? AND metodo = ? "
				+ "AND criado_em >= ? ORDER BY id DESC LIMIT 1")
			.params(sessao.usuarioId(), rota, metodo, agora(janela.negated()))
			.query((rs, n) -> 1)
			.optional()
			.isPresent();
	}

	private String agora(Duration deslocamento) {
		return LocalDateTime.now(relogio).plus(deslocamento).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}
}
