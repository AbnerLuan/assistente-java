package br.com.confirmia.assistente.conversas;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/** A hora local sem fuso, em segundos, no texto que o banco guarda em {@code criado_em} e afins. */
final class AgoraDoBanco {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private AgoraDoBanco() {
	}

	static String agora(Clock relogio) {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}
}
