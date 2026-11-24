package br.com.confirmia.assistente.atendimento;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.NumeroCriado;

/** Trata o {@link NumeroCriado} (spec 23b, D3) na thread de quem publicou: garante a configuração do número (garantir_config). */
@Component
@NoPerfilAtendimento
class AoCriarNumero {

	private final ConfigDoAtendimento configs;

	AoCriarNumero(ConfigDoAtendimento configs) {
		this.configs = configs;
	}

	@EventListener
	void aoCriar(NumeroCriado evento) {
		configs.garantirConfig(evento.numeroId());
	}
}
