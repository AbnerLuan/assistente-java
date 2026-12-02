package br.com.confirmia.assistente.agenda.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** O horário ocupado na borda do painel (DAG3.4): vira o 409 com {@code detail}, {@code codigo}, os {@code conflitos} e as {@code alternativas} do motor, já no fuso da agenda. */
final class ConflitoDeHorario extends RuntimeException {

	static final String DETALHE = "Esse horário já está ocupado.";

	private final transient Map<String, Object> corpo;

	ConflitoDeHorario(Map<String, Object> corpo) {
		super("horario_ocupado", null, false, false);
		this.corpo = corpo;
	}

	static Map<String, Object> corpo(List<Map<String, Object>> conflitos, List<Map<String, Object>> alternativas) {
		var m = new LinkedHashMap<String, Object>();
		m.put("detail", DETALHE);
		m.put("codigo", "horario_ocupado");
		m.put("conflitos", conflitos);
		m.put("alternativas", alternativas);
		return m;
	}

	Map<String, Object> corpo() {
		return corpo;
	}
}
