package br.com.confirmia.assistente.atendimento.agenda;

import java.time.LocalTime;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code assistente.agenda.envios.*}: os freios da mensagem ativa da agenda ao contato (D11). O teto de mensagens por número e por dia (1 a 500, padrão 40) e a janela diária no fuso da
 * agenda (padrão 08:00 às 20:00; o início tem de ser antes do fim). Fora disso a subida cai sem citar o valor.
 */
@ConfigurationProperties("assistente.agenda.envios")
record PropriedadesDosEnviosDaAgenda(int tetoPorNumeroDia, LocalTime janelaInicio, LocalTime janelaFim) {

	static final int TETO_MIN = 1;
	static final int TETO_MAX = 500;

	@ConstructorBinding
	PropriedadesDosEnviosDaAgenda(@DefaultValue("40") int tetoPorNumeroDia, @DefaultValue("08:00") LocalTime janelaInicio,
			@DefaultValue("20:00") LocalTime janelaFim) {
		if (tetoPorNumeroDia < TETO_MIN || tetoPorNumeroDia > TETO_MAX) {
			throw new IllegalArgumentException("assistente.agenda.envios.teto-por-numero-dia precisa ser de " + TETO_MIN + " a " + TETO_MAX);
		}
		if (!janelaInicio.isBefore(janelaFim)) {
			throw new IllegalArgumentException("assistente.agenda.envios.janela-inicio precisa ser antes de janela-fim");
		}
		this.tetoPorNumeroDia = tetoPorNumeroDia;
		this.janelaInicio = janelaInicio;
		this.janelaFim = janelaFim;
	}
}
