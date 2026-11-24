package br.com.confirmia.assistente.central;

import java.time.ZoneId;

/** O fuso em que a Central conta "hoje", a competência e a hora dos lembretes e das revisões. */
final class FusoDaCentral {

	static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	private FusoDaCentral() {
	}
}
