package br.com.confirmia.assistente.base.equipe.suporte;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/** O mês de agora, no fuso da instalação (o do {@link Clock}): do primeiro dia 00:00 ao primeiro dia do mês seguinte, para somar o suporte do mês. */
record JanelaDoMes(OffsetDateTime inicio, OffsetDateTime fim) {

	static JanelaDoMes de(Clock relogio) {
		ZonedDateTime primeiro = ZonedDateTime.now(relogio).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS);
		return new JanelaDoMes(primeiro.toOffsetDateTime(), primeiro.plusMonths(1).toOffsetDateTime());
	}
}
