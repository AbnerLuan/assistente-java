package br.com.confirmia.assistente.atendimento.envios;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/** O {@code _agora_txt}/{@code _depois} do Python: a hora local do Clock em texto ISO de segundos (as comparações são de texto). */
final class TempoDoEnvio {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private TempoDoEnvio() {
	}

	static LocalDateTime momento(Clock relogio) {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
	}

	static String formatar(LocalDateTime momento) {
		return momento.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	static String agora(Clock relogio) {
		return formatar(LocalDateTime.now(relogio));
	}

	static String depois(Clock relogio, long segundos) {
		return formatar(LocalDateTime.now(relogio).plusSeconds(segundos));
	}
}
