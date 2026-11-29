package br.com.confirmia.assistente.atendimento;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.nicho.AgenteDoNumero;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.NumeroCriado;

/** Trata o {@link NumeroCriado} (spec 23b, D3) na thread de quem publicou: garante a configuração do número (garantir_config) e faz nascer o agente dele a partir do modelo do segmento (spec I3). */
@Component
@NoPerfilAtendimento
class AoCriarNumero {

	private final ConfigDoAtendimento configs;
	private final AgenteDoNumero agente;

	AoCriarNumero(ConfigDoAtendimento configs, AgenteDoNumero agente) {
		this.configs = configs;
		this.agente = agente;
	}

	@EventListener
	void aoCriar(NumeroCriado evento) {
		configs.garantirConfig(evento.numeroId());
		// Spec I3: o agente do número nasce do modelo do segmento do cliente (não faz nada sem segmento ou com a chave do nicho desligada)
		agente.nascer(evento.numeroId());
	}
}
