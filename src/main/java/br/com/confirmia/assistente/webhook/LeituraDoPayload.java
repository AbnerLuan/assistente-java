package br.com.confirmia.assistente.webhook;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Leituras tolerantes do JSON que a Evolution manda: objeto ausente vira vazio, só texto é texto, valor "vazio" é falso. */
public final class LeituraDoPayload {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private LeituraDoPayload() {
	}

	/**
	 * O mesmo documento sem U+0000 em nenhum texto (valor ou nome de chave): o PostgreSQL não grava NUL em texto, e o
	 * webhook nunca falha para a Evolution, então o NUL do WhatsApp é removido num ponto só, antes de qualquer leitura.
	 */
	public static JsonNode semNul(JsonNode no) {
		if (no == null) {
			return null;
		}
		if (no.isString()) {
			String texto = no.asString();
			return texto.indexOf(0) >= 0 ? JSON.getNodeFactory().stringNode(texto.replace("\0", "")) : no;
		}
		if (no.isObject()) {
			var novo = JSON.createObjectNode();
			for (var campo : no.properties()) {
				// o pushName já passa por Jids.limparNome, que trata o NUL como controle (vira espaço): fica cru
				boolean pushName = "pushName".equals(campo.getKey()) && campo.getValue().isString();
				novo.set(campo.getKey().replace("\0", ""), pushName ? campo.getValue() : semNul(campo.getValue()));
			}
			return novo;
		}
		if (no.isArray()) {
			var novo = JSON.createArrayNode();
			for (JsonNode item : no) {
				novo.add(semNul(item));
			}
			return novo;
		}
		return no;
	}

	/** O próprio objeto, ou um vazio. */
	public static JsonNode objeto(JsonNode no) {
		return no != null && no.isObject() ? no : JSON.createObjectNode();
	}

	/** O texto, se o nó for texto; senão null. */
	public static String texto(JsonNode no) {
		return no != null && no.isString() ? no.asString() : null;
	}

	/** "Verdadeiro" do JSON: booleano true, número diferente de zero (NaN conta), texto ou coleção não vazios. */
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

	/** O primeiro candidato verdadeiro, como texto; se ele não for texto, ou se nenhum for, vira "". */
	public static String primeiroVerdadeiroComoTexto(JsonNode... candidatos) {
		for (JsonNode c : candidatos) {
			if (verdadeiro(c)) {
				return c.isString() ? c.asString() : "";
			}
		}
		return "";
	}

	/** O {@code key.id}, só se for texto não vazio; senão null. */
	public static @Nullable String idDaMensagem(JsonNode key) {
		String id = texto(key.get("id"));
		return id != null && !id.isEmpty() ? id : null;
	}

	/** Até 60 caracteres do valor, para o log; "None" quando não há valor. */
	public static String resumo(JsonNode valor) {
		String texto = valor == null ? "None" : valor.toString();
		return texto.length() > 60 ? texto.substring(0, 60) : texto;
	}

	/** O texto simples da mensagem: conversation ou extendedTextMessage.text, só se for texto. */
	public static String textoSimples(JsonNode data) {
		JsonNode message = objeto(data.get("message"));
		return primeiroVerdadeiroComoTexto(message.get("conversation"), objeto(message.get("extendedTextMessage")).get("text"));
	}
}
