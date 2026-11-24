package br.com.confirmia.assistente.webhook;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Leituras tolerantes do JSON que a Evolution manda: objeto ausente vira vazio, só texto é texto, valor "vazio" é falso. */
public final class LeituraDoPayload {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private LeituraDoPayload() {
	}

	/** O {@code _dict}: o próprio objeto, ou um vazio. */
	public static JsonNode objeto(JsonNode no) {
		return no != null && no.isObject() ? no : JSON.createObjectNode();
	}

	/** O texto, se o nó for texto; senão null. */
	public static String texto(JsonNode no) {
		return no != null && no.isString() ? no.asString() : null;
	}

	/** O {@code bool()} do Python sobre o JSON. */
	public static boolean verdadeiro(JsonNode no) {
		if (no == null || no.isNull() || no.isMissingNode()) {
			return false;
		}
		if (no.isBoolean()) {
			return no.asBoolean();
		}
		if (no.isNumber()) {
			double d = no.doubleValue();
			return Double.isNaN(d) || d != 0;
		}
		if (no.isString()) {
			return !no.asString().isEmpty();
		}
		return no.size() > 0;
	}

	/** {@code a.get(x) or b.get(y) or ""} sobre texto: o primeiro verdadeiro; se não for texto, vira "". */
	public static String primeiroVerdadeiroComoTexto(JsonNode... candidatos) {
		for (JsonNode c : candidatos) {
			if (verdadeiro(c)) {
				return c.isString() ? c.asString() : "";
			}
		}
		return "";
	}

	/** O {@code _texto_simples} do roteamento: conversation ou extendedTextMessage.text, só se for texto. */
	public static String textoSimples(JsonNode data) {
		JsonNode message = objeto(data.get("message"));
		return primeiroVerdadeiroComoTexto(message.get("conversation"), objeto(message.get("extendedTextMessage")).get("text"));
	}
}
