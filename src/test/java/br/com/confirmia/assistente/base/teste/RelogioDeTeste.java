package br.com.confirmia.assistente.base.teste;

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
	private final MonotonicoDeTeste monotonico = new MonotonicoDeTeste();

	/** O monotonico (D5 da spec 07): anda junto com {@link #avancar} e {@link #definir}, nunca volta. */
	public MonotonicoDeTeste monotonico() {
		return monotonico;
	}

	public void definir(LocalDateTime local) {
		Instant novo = local.atZone(ZONA).toInstant();
		if (novo.isAfter(agora)) {
			monotonico.avancar(Duration.between(agora, novo));
		}
		agora = novo;
	}

	/** Um instante com fuso explicito (UTC): o jeito de montar o "agora" nos testes que dependem do dia local (spec 11c, D17). */
	public void definir(Instant instante) {
		if (instante.isAfter(agora)) {
			monotonico.avancar(Duration.between(agora, instante));
		}
		agora = instante;
	}

	public void avancar(Duration tempo) {
		agora = agora.plus(tempo);
		monotonico.avancar(tempo);
	}

	private ZoneId zona = ZONA;

	/** Spec 15 (CA15.8, CA15.11): a zona do Clock injetado muda (ex.: UTC); o teste TEM de chamar {@link #restaurarZona()} ao fim. */
	public void definirZona(ZoneId nova) {
		zona = nova;
	}

	public void restaurarZona() {
		zona = ZONA;
	}

	@Override
	public ZoneId getZone() {
		return zona;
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
