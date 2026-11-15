package br.com.confirmia.assistente.nucleo;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** Relógio parado e ajustável (a fixture `relogio` do Python). Fuso fixo, para o teste não depender da máquina. */
public class RelogioDeTeste extends Clock {

	public static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");
	public static final LocalDateTime INICIO = LocalDateTime.of(2026, 10, 12, 10, 0, 0);

	private Instant agora = INICIO.atZone(ZONA).toInstant();

	public void definir(LocalDateTime local) {
		agora = local.atZone(ZONA).toInstant();
	}

	public void avancar(Duration tempo) {
		agora = agora.plus(tempo);
	}

	@Override
	public ZoneId getZone() {
		return ZONA;
	}

	@Override
	public Clock withZone(ZoneId zona) {
		return this;
	}

	@Override
	public Instant instant() {
		return agora;
	}
}
