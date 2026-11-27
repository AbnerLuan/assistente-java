package br.com.confirmia.assistente.suporte;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.jspecify.annotations.Nullable;

/**
 * O "dia do teste" (spec Suporte, D4): dias corridos desde o início do teste, no fuso da instalação (o do {@link Clock}). O dia do início é o dia 0. Sem início, ou com o
 * início ainda no futuro, não há dia.
 */
final class DiaDoTeste {

	private DiaDoTeste() {
	}

	static @Nullable Integer de(@Nullable String inicio, Clock relogio) {
		if (inicio == null || inicio.length() < 10) {
			return null;
		}
		long dias = ChronoUnit.DAYS.between(LocalDate.parse(inicio.substring(0, 10)), LocalDate.now(relogio));
		return dias < 0 ? null : (int) dias;
	}
}
