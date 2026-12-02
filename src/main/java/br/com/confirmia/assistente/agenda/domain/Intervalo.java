package br.com.confirmia.assistente.agenda.domain;

import java.time.Duration;
import java.time.Instant;

/** Um intervalo de tempo {@code [inicio, fim)}. */
public record Intervalo(Instant inicio, Instant fim) {

	public Intervalo {
		if (!fim.isAfter(inicio)) {
			throw new IllegalArgumentException("intervalo vazio ou invertido");
		}
	}

	public boolean sobrepoe(Intervalo outro) {
		return inicio.isBefore(outro.fim) && outro.inicio.isBefore(fim);
	}

	public boolean contem(Intervalo outro) {
		return !outro.inicio.isBefore(inicio) && !outro.fim.isAfter(fim);
	}

	public long minutos() {
		return Duration.between(inicio, fim).toMinutes();
	}
}
