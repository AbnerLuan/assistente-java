package br.com.confirmia.assistente.nucleo;

import java.util.Map;

import org.springframework.stereotype.Component;

/** O {@link AmbienteDoProcesso} de produção: o {@code System.getenv()}. */
@Component
class AmbienteDoSistema implements AmbienteDoProcesso {

	@Override
	public Map<String, String> variaveis() {
		return System.getenv();
	}
}
