package br.com.confirmia.assistente.numeros.banco;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;

/**
 * modulos.numero_criado: só o módulo atendimento tem gancho (garantir_config), que passa a ser o do
 * {@link ConfigDoAtendimento} (spec 12a, D7), sem duplicar o INSERT. No PESSOAL o módulo nem existe: nada a fazer. Falha só vira log.
 */
@Component
public class GanchoNumeroCriado {

	private static final Logger log = LoggerFactory.getLogger(GanchoNumeroCriado.class);

	private final ObjectProvider<ConfigDoAtendimento> configs;

	public GanchoNumeroCriado(ObjectProvider<ConfigDoAtendimento> configs) {
		this.configs = configs;
	}

	public void numeroCriado(long numeroId, boolean atendimento) {
		if (!atendimento) {
			return;
		}
		try {
			ConfigDoAtendimento config = configs.getIfAvailable();
			if (config != null) {
				config.garantirConfig(numeroId);
			}
		}
		catch (RuntimeException e) {
			log.error("Módulo atendimento: falha no gancho de número criado ({})", numeroId, e);
		}
	}
}
