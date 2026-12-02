package br.com.confirmia.assistente.atendimento.agenda;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** {@code assistente.agenda.envios.*}: o teto de mensagens ativas da agenda por número e por dia (D11). */
@ConfigurationProperties("assistente.agenda.envios")
record PropriedadesDosEnviosDaAgenda(@DefaultValue("40") int tetoPorNumeroDia) {
}
