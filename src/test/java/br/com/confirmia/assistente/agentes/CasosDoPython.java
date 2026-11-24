package br.com.confirmia.assistente.agentes;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.params.provider.Arguments;

import tools.jackson.databind.JsonNode;

/**
 * Os casos gerados pelo Python 3.13 (src/test/resources/python/gerar_fixtures_central.py casos): cada um traz a entrada
 * (com o tipo do Python: int, float, str, bool, null, json) e o que o central.py devolveu (a saída, a mensagem do erro, o
 * corpo que iria à Central, o caminho e a query). É a medida de "mesmos textos e mesmas mensagens" do Python.
 */
final class CasosDoPython {

	private static final JsonNode RAIZ;

	static {
		try (var in = CasosDoPython.class.getResourceAsStream("/central/casos-python.json")) {
			RAIZ = ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private CasosDoPython() {
	}

	static JsonNode secao(String nome) {
		return RAIZ.get(nome);
	}

	/** Um argumento a argumento: os casos de uma seção como Arguments (rótulo, caso). */
	static Stream<Arguments> casos(String nome) {
		var lista = new ArrayList<Arguments>();
		int i = 0;
		for (JsonNode caso : secao(nome)) {
			lista.add(Arguments.of(String.format("%03d %s", i++, rotulo(caso)), caso));
		}
		return lista.stream();
	}

	private static String rotulo(JsonNode caso) {
		String s = caso.has("ferramenta") ? caso.get("ferramenta").asString() + " " + caso.get("args").toString()
				: caso.get("entrada").toString();
		s = s.replaceAll("\\p{Cntrl}", "?");
		return s.length() > 90 ? s.substring(0, 90) + "..." : s;
	}

	/** O valor tipado como o modelo o mandaria (int vira Integer, Long ou BigInteger, como o parser de JSON o faria). */
	static Object valor(JsonNode tipado) {
		String tipo = tipado.get("t").asString();
		switch (tipo) {
			case "null" :
				return null;
			case "bool" :
				return tipado.get("v").asBoolean();
			case "int" : {
				var n = new BigInteger(tipado.get("v").asString());
				if (n.bitLength() < 32) {
					return n.intValue();
				}
				if (n.bitLength() < 64) {
					return n.longValue();
				}
				return n;
			}
			case "float" : {
				String v = tipado.get("v").asString();
				return switch (v) {
					case "nan" -> Double.NaN;
					case "inf" -> Double.POSITIVE_INFINITY;
					case "-inf" -> Double.NEGATIVE_INFINITY;
					default -> Double.parseDouble(v);
				};
			}
			case "str" :
				return tipado.get("v").asString();
			case "json" :
				return ServidorLoopback.JSON.convertValue(tipado.get("v"), Object.class);
			default :
				throw new IllegalArgumentException(tipo);
		}
	}

	/** Os argumentos do caso, na ordem em que o Python os recebeu. */
	static Map<String, Object> argumentos(JsonNode obj) {
		var m = new LinkedHashMap<String, Object>();
		for (var e : obj.properties()) {
			m.put(e.getKey(), valor(e.getValue()));
		}
		return m;
	}

	static List<String> textos(JsonNode lista) {
		var l = new ArrayList<String>();
		lista.forEach(n -> l.add(n.asString()));
		return l;
	}
}
