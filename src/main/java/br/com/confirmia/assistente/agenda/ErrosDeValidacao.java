package br.com.confirmia.assistente.agenda;

import java.util.LinkedHashMap;
import java.util.Map;

/** A configuração recusada: campo -> mensagem em português. */
public class ErrosDeValidacao extends RuntimeException {

	private final Map<String, String> campos;

	public ErrosDeValidacao(Map<String, String> campos) {
		super("configuração da agenda inválida: " + String.join(", ", campos.keySet()));
		this.campos = new LinkedHashMap<>(campos);
	}

	public Map<String, String> campos() {
		return campos;
	}
}
