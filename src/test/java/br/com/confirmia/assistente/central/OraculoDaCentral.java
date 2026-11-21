package br.com.confirmia.assistente.central;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.provider.Arguments;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O oraculo do Python novo (commit 2615734) para os testes unitarios da spec 11c: o {@code casos-python.json}, gerado por
 * {@code src/test/resources/python/gerar_fixtures_central.py casos --raiz-python <extracao>}. Cada entrada traz o valor com o tipo do
 * Python ({"t":"int","v":"12"}, {"t":"str",...}, {"t":"json",...}) e o que o central.py devolveu (a saida canonica ou a mensagem do erro).
 */
final class OraculoDaCentral {

	static final JsonMapper JSON = JsonMapper.builder().build();
	private static final JsonNode RAIZ;

	static {
		try (var in = OraculoDaCentral.class.getResourceAsStream("/central/casos-python.json")) {
			RAIZ = JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private OraculoDaCentral() {
	}

	static JsonNode secao(String nome) {
		return RAIZ.get(nome);
	}

	/** O valor tipado do Python como o modelo o mandaria, em arvore JSON (int vira IntNode/LongNode/BigIntegerNode, nan vira DoubleNode.NaN). */
	static JsonNode no(JsonNode tipado) {
		String tipo = tipado.get("t").asString();
		return switch (tipo) {
			case "null" -> JSON.nullNode();
			case "bool" -> JSON.valueToTree(tipado.get("v").asBoolean());
			case "int" -> JSON.valueToTree(new BigInteger(tipado.get("v").asString()).bitLength() < 32
					? (Object) new BigInteger(tipado.get("v").asString()).intValue()
					: new BigInteger(tipado.get("v").asString()).bitLength() < 64 ? (Object) new BigInteger(tipado.get("v").asString()).longValue()
							: (Object) new BigInteger(tipado.get("v").asString()));
			case "float" -> {
				String v = tipado.get("v").asString();
				yield JSON.valueToTree(switch (v) {
					case "nan" -> Double.NaN;
					case "inf" -> Double.POSITIVE_INFINITY;
					case "-inf" -> Double.NEGATIVE_INFINITY;
					default -> Double.parseDouble(v);
				});
			}
			case "str" -> JSON.valueToTree(tipado.get("v").asString());
			case "json" -> tipado.get("v");
			default -> throw new IllegalArgumentException(tipo);
		};
	}

	static List<String> textos(JsonNode lista) {
		var l = new ArrayList<String>();
		lista.forEach(n -> l.add(n.asString()));
		return l;
	}

	static Stream<Arguments> casos(String secao, java.util.function.Function<JsonNode, String> rotulo) {
		var lista = new ArrayList<Arguments>();
		int i = 0;
		for (JsonNode caso : secao(secao)) {
			String r = rotulo.apply(caso).replaceAll("\\p{Cntrl}", "?");
			lista.add(Arguments.of(String.format("%04d %s", i++, r.length() > 80 ? r.substring(0, 80) : r), caso));
		}
		return lista.stream();
	}
}
