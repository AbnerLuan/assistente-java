package br.com.confirmia.assistente.agenda.infra;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.domain.PreferenciaDaEspera;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O {@code preferencia_json} da entrada da lista de espera: {@code {"dias":["qui"],"periodos":["tarde"]}}, em ordem da semana. Na leitura, valor desconhecido é ignorado: a linha nunca quebra a volta. */
public final class PreferenciaEmJson {

	static final List<String> CODIGOS_DOS_DIAS = List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom");
	private static String codigoDoPeriodo(Periodo p) {
		return switch (p) {
			case MANHA -> "manha";
			case TARDE -> "tarde";
			case NOITE -> "noite";
		};
	}

	private static @org.jspecify.annotations.Nullable Periodo periodoDoCodigo(String codigo) {
		return switch (codigo) {
			case "manha" -> Periodo.MANHA;
			case "tarde" -> Periodo.TARDE;
			case "noite" -> Periodo.NOITE;
			default -> null;
		};
	}
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private PreferenciaEmJson() {
	}

	public static String escrever(PreferenciaDaEspera p) {
		var objeto = JSON.createObjectNode();
		if (!p.dias().isEmpty()) {
			var lista = objeto.putArray("dias");
			p.dias().stream().sorted().forEach(d -> lista.add(CODIGOS_DOS_DIAS.get(d.getValue() - 1)));
		}
		if (!p.periodos().isEmpty()) {
			var lista = objeto.putArray("periodos");
			p.periodos().stream().sorted().forEach(x -> lista.add(codigoDoPeriodo(x)));
		}
		return JSON.writeValueAsString(objeto);
	}

	public static PreferenciaDaEspera ler(String texto) {
		JsonNode no;
		try {
			no = JSON.readTree(texto);
		}
		catch (RuntimeException invalido) {
			return PreferenciaDaEspera.vazia();
		}
		if (no == null || !no.isObject()) {
			return PreferenciaDaEspera.vazia();
		}
		Set<DayOfWeek> dias = EnumSet.noneOf(DayOfWeek.class);
		for (String codigo : textos(no.get("dias"))) {
			int i = CODIGOS_DOS_DIAS.indexOf(codigo);
			if (i >= 0) {
				dias.add(DayOfWeek.of(i + 1));
			}
		}
		Set<Periodo> periodos = EnumSet.noneOf(Periodo.class);
		for (String codigo : textos(no.get("periodos"))) {
			Periodo periodo = periodoDoCodigo(codigo);
			if (periodo != null) {
				periodos.add(periodo);
			}
		}
		return new PreferenciaDaEspera(dias, periodos);
	}

	private static List<String> textos(JsonNode lista) {
		var saida = new ArrayList<String>();
		if (lista != null && lista.isArray()) {
			for (JsonNode item : lista) {
				if (item.isString()) {
					saida.add(item.asString());
				}
			}
		}
		return saida;
	}
}
