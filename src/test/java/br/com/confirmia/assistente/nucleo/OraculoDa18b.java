package br.com.confirmia.assistente.nucleo;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O oraculo da spec 18b: saidas do caminho_relativo_seguro e do mascarar_segredos do Python, geradas por
 * {@code src/test/resources/python/gerar_oraculo_18b.py} contra a extracao do commit 2615734 (nunca o working tree do repo Python).
 */
public final class OraculoDa18b {

	public record CaminhoSeguro(String entrada, boolean seguro) {
		@Override
		public String toString() {
			String curta = entrada.length() > 40 ? entrada.substring(0, 40) + "…(" + entrada.length() + ")" : entrada;
			return curta.replace("\u0000", "\\0") + " -> " + seguro;
		}
	}

	public record CasoDeMascara(Map<String, String> env, String texto, String saida) {
		@Override
		public String toString() {
			String curto = texto.length() > 50 ? texto.substring(0, 50) + "…" : texto;
			return "env=" + env.keySet() + " texto=" + curto;
		}
	}

	private static final JsonNode RAIZ = carregar();

	private OraculoDa18b() {
	}

	private static JsonNode carregar() {
		try (InputStream in = OraculoDa18b.class.getResourceAsStream("/painel/oraculo-18b.json")) {
			return JsonMapper.builder().build().readTree(in);
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	public static List<CaminhoSeguro> caminhos() {
		var lista = new ArrayList<CaminhoSeguro>();
		RAIZ.get("caminhoSeguro").forEach(n -> lista.add(new CaminhoSeguro(n.get("entrada").asString(), n.get("seguro").asBoolean())));
		return lista;
	}

	public static List<String> travessias() {
		var lista = new ArrayList<String>();
		RAIZ.get("travessias").forEach(n -> lista.add(n.asString()));
		return lista;
	}

	public static List<CasoDeMascara> mascara() {
		var lista = new ArrayList<CasoDeMascara>();
		RAIZ.get("mascara").forEach(n -> {
			var env = new LinkedHashMap<String, String>();
			n.get("env").properties().forEach(e -> env.put(e.getKey(), e.getValue().asString()));
			lista.add(new CasoDeMascara(env, n.get("texto").asString(), n.get("saida").asString()));
		});
		return lista;
	}
}
