package br.com.confirmia.assistente.atendimento.assistente;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.config.Segredos;

/** A configuração de produção: a chave pelo {@link Segredos} e o modelo de {@code ASSISTENTE_TECNICA_MODELO}. */
@Component
@NoPerfilAtendimento
class ConfigDaAssistenteDoAmbiente implements ConfigDaAssistente {

	private final Segredos segredos;
	private final String modelo;

	ConfigDaAssistenteDoAmbiente(Segredos segredos, @Value("${assistente.atendimento.assistente-modelo:}") String modelo) {
		this.segredos = segredos;
		this.modelo = modelo;
	}

	@Override
	public String chaveDaApi() {
		return segredos.anthropicApiKey();
	}

	@Override
	public String modeloPedido() {
		return modelo;
	}
}
