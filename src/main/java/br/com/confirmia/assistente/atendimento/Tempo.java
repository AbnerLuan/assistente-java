package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAmount;

/** O tempo do módulo: tudo pelo Clock (relogio.py), em texto ISO local sem fuso e em segundos, como o db.agora(). */
final class Tempo {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private Tempo() {
	}

	/** db.agora(): a hora local do Clock, em segundos. */
	static String agora(Clock relogio) {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	/** O {@code _mais} do Python: o momento mais um delta (negativo para voltar), em segundos. */
	static String mais(String momento, TemporalAmount delta) {
		return LocalDateTime.parse(momento).plus(delta).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	static String formatar(LocalDateTime momento) {
		return momento.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	/** {@code (agora - desde) / timedelta(minutes=1)}. */
	static double minutos(String desde, String agora) {
		return ChronoUnit.MILLIS.between(LocalDateTime.parse(desde), LocalDateTime.parse(agora)) / 60000.0;
	}
}
