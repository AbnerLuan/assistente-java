package br.com.confirmia.assistente.servicos;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.nucleo.Erros;
import br.com.confirmia.assistente.nucleo.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os corpos do serviço (rotas.py:1231-1241 e 1306-1313: ServicoIn e ServicoTesteIn), validados como o pydantic v2. */
final class ModelosDeServico {

	private static final String PADRAO_URL = "^https?://";

	private ModelosDeServico() {
	}

	record ServicoIn(String nome, String webhookUrl, Map<String, String> headers, boolean ativo,
			Boolean permiteRedeInterna) {
	}

	record ServicoTesteIn(String nome, String webhookUrl, Map<String, String> headers, Boolean permiteRedeInterna) {
	}

	static ServicoIn lerServicoIn(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		String nome = null;
		JsonNode no = obj.get("nome");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "nome"), obj);
		}
		else if (!Pydantic.surrogateSolto(erros, Pydantic.loc(base, "nome"), no)) {
			nome = Pydantic.texto(erros, Pydantic.loc(base, "nome"), no, true, 1, 100, null);
		}
		String url = lerUrl(obj, base, erros);
		Map<String, String> headers = lerHeaders(obj, base, erros);
		boolean ativo = true;
		no = obj.get("ativo");
		if (no != null) {
			Boolean valor = Pydantic.booleano(erros, Pydantic.loc(base, "ativo"), no);
			if (valor != null) {
				ativo = valor;
			}
		}
		Boolean permite = lerPermite(obj, base, erros);
		return erros.tamanho() > antes ? null : new ServicoIn(nome, url, headers, ativo, permite);
	}

	static ServicoTesteIn lerServicoTesteIn(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		String nome = "";
		JsonNode no = obj.get("nome");
		if (no != null && !Pydantic.surrogateSolto(erros, Pydantic.loc(base, "nome"), no)) {
			nome = Pydantic.texto(erros, Pydantic.loc(base, "nome"), no, false, null, 120, null);
		}
		String url = lerUrl(obj, base, erros);
		Map<String, String> headers = lerHeaders(obj, base, erros);
		Boolean permite = lerPermite(obj, base, erros);
		return erros.tamanho() > antes ? null : new ServicoTesteIn(nome, url, headers, permite);
	}

	/** {@code Field(pattern=r"^https?://")}: o regex do pydantic procura, não exige o texto todo. */
	private static String lerUrl(JsonNode obj, List<Object> base, Erros erros) {
		JsonNode no = obj.get("webhook_url");
		var loc = Pydantic.loc(base, "webhook_url");
		if (no == null) {
			Pydantic.faltando(erros, loc, obj);
			return null;
		}
		if (Pydantic.surrogateSolto(erros, loc, no)) {
			return null;
		}
		String url = Pydantic.texto(erros, loc, no, false, null, null, null);
		if (url != null && !url.startsWith("http://") && !url.startsWith("https://")) {
			var ctx = new LinkedHashMap<String, Object>();
			ctx.put("pattern", PADRAO_URL);
			erros.adicionar("string_pattern_mismatch", loc, "String should match pattern '" + PADRAO_URL + "'", url, ctx);
			return null;
		}
		return url;
	}

	/** {@code dict[str, str]} com o AfterValidator {@link HeadersDeServico}: só roda se o dict em si é válido. */
	private static Map<String, String> lerHeaders(JsonNode obj, List<Object> base, Erros erros) {
		var vazio = new LinkedHashMap<String, String>();
		JsonNode no = obj.get("headers");
		if (no == null) {
			return vazio;
		}
		var loc = Pydantic.loc(base, "headers");
		if (!no.isObject()) {
			erros.adicionar("dict_type", loc, "Input should be a valid dictionary", no);
			return null;
		}
		int antes = erros.tamanho();
		var lidos = new LinkedHashMap<String, String>();
		for (String chave : no.propertyNames()) {
			String valor = Pydantic.texto(erros, Pydantic.loc(loc, chave), no.get(chave), false, null, null, null);
			if (valor != null) {
				lidos.put(chave, valor);
			}
		}
		if (erros.tamanho() > antes) {
			return null;
		}
		try {
			return HeadersDeServico.validar(lidos);
		}
		catch (IllegalArgumentException invalido) {
			erros.adicionar("value_error", loc, "Value error, " + invalido.getMessage(), no);
			return null;
		}
	}

	/** {@code bool | None}: nulo vale "não enviado". */
	private static Boolean lerPermite(JsonNode obj, List<Object> base, Erros erros) {
		JsonNode no = obj.get("permite_rede_interna");
		if (no == null || no.isNull()) {
			return null;
		}
		return Pydantic.booleano(erros, Pydantic.loc(base, "permite_rede_interna"), no);
	}
}
