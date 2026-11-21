package br.com.confirmia.assistente.nucleo;

import java.time.Duration;

/** Os prazos do desligamento ordenado (spec 18b, D9). Constantes: o comportamento (drenagem, prazo por fase) ainda nao existe. */
public final class PrazosDoDesligamento {

	public static final Duration PRAZO_HTTP_E_WEBHOOK = Duration.ofSeconds(25);
	public static final Duration PRAZO_LEMBRETES = Duration.ofSeconds(30);
	public static final Duration PRAZO_LOGS = Duration.ofSeconds(5);
	public static final Duration PIOR_CASO = PRAZO_HTTP_E_WEBHOOK.plus(PRAZO_LEMBRETES).plus(PRAZO_LOGS);

	private PrazosDoDesligamento() {
	}
}
