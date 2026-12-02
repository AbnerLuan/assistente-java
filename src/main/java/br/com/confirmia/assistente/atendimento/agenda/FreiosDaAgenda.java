package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os freios da mensagem ativa da agenda ao contato (AG4, DG4.14 e D11): a janela de 08:00 às 20:00 no fuso da agenda e o teto por número e dia. O espaçamento aleatório é da AG5 (a
 * resposta a quem pediu não espera).
 */
@Component
@EnableConfigurationProperties(PropriedadesDosEnviosDaAgenda.class)
@NoPerfilAtendimento
class FreiosDaAgenda {

	static final int ABRE = 8;
	static final int FECHA = 20;

	private final EnviosDaAgenda envios;
	private final int tetoPorNumeroDia;

	FreiosDaAgenda(EnviosDaAgenda envios, PropriedadesDosEnviosDaAgenda propriedades) {
		this.envios = envios;
		this.tetoPorNumeroDia = propriedades.tetoPorNumeroDia();
	}

	/** Dentro da janela? Fora dela a mensagem espera: o varredor a manda quando abrir (às 08:00). */
	boolean dentroDaJanela(Instant agora, ZoneId fuso) {
		int hora = agora.atZone(fuso).getHour();
		return hora >= ABRE && hora < FECHA;
	}

	/** O número já chegou ao teto de mensagens ativas da agenda hoje (no fuso da agenda)? */
	boolean tetoAtingido(Instant agora, ZoneId fuso, long numeroId) {
		ZonedDateTime comeco = agora.atZone(fuso).toLocalDate().atStartOfDay(fuso);
		return envios.mensagensAoContatoDesde(numeroId, comeco.toInstant()) >= tetoPorNumeroDia;
	}
}
