package br.com.confirmia.assistente.atendimento.painel;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/** O {@code db.agora()} do painel: a hora local do Clock em texto ISO de segundos (nunca {@code Instant.now()} direto). */
final class RelogioDoPainel {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private RelogioDoPainel() {
	}

	static String agora(Clock relogio) {
		return formatar(LocalDateTime.now(relogio));
	}

	static String formatar(LocalDateTime momento) {
		return momento.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}
}
