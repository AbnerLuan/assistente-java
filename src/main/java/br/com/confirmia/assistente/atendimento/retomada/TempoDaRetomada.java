package br.com.confirmia.assistente.atendimento.retomada;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * O tempo da retomada: o banco guarda e devolve a hora local da instalação em segundos ({@code uuuu-MM-dd'T'HH:mm:ss}, ver o adaptador da borda), então
 * tudo converte por aqui, com o {@link Clock} injetado (nunca {@code Instant.now()}).
 */
final class TempoDaRetomada {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private TempoDaRetomada() {
	}

	static String formatar(LocalDateTime momento) {
		return momento.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	static String agora(Clock relogio) {
		return formatar(LocalDateTime.now(relogio));
	}

	static String depoisDe(Clock relogio, long segundos) {
		return formatar(LocalDateTime.now(relogio).plusSeconds(segundos));
	}

	static String segundosAtras(Clock relogio, long segundos) {
		return formatar(LocalDateTime.now(relogio).minusSeconds(segundos));
	}

	static String antesDe(Clock relogio, long dias) {
		return formatar(LocalDateTime.now(relogio).minusDays(dias));
	}

	/** O texto do banco como instante, no fuso da instalação (o do relógio). */
	static ZonedDateTime instante(String texto, Clock relogio) {
		return LocalDateTime.parse(texto).atZone(relogio.getZone());
	}

	static String texto(ZonedDateTime instante, ZoneId fusoDaInstalacao) {
		return formatar(instante.withZoneSameInstant(fusoDaInstalacao).toLocalDateTime());
	}
}
