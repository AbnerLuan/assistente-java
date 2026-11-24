package br.com.confirmia.assistente.numeros.banco;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.numeros.NumeroCriado;

/**
 * modulos.numero_criado: publica o evento síncrono {@link NumeroCriado}, que o módulo atendimento trata (garantir_config, spec 12a,
 * D7). No PESSOAL não há o que fazer e nem se publica. Falha de quem trata só vira log.
 */
@Component
public class GanchoNumeroCriado {

	private static final Logger log = LoggerFactory.getLogger(GanchoNumeroCriado.class);

	private final ApplicationEventPublisher eventos;

	public GanchoNumeroCriado(ApplicationEventPublisher eventos) {
		this.eventos = eventos;
	}

	public void numeroCriado(long numeroId, boolean atendimento) {
		if (!atendimento) {
			return;
		}
		try {
			eventos.publishEvent(new NumeroCriado(numeroId));
		}
		catch (RuntimeException e) {
			log.error("Módulo atendimento: falha no gancho de número criado ({})", numeroId, e);
		}
	}
}
