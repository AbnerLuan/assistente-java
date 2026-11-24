package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;

import br.com.confirmia.assistente.base.json.ReprDeFloat;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;

/**
 * O {@code str(x)} do Python sobre um valor JSON (agentes.py:267, :79 e :277: o que o modelo manda em {@code termos} e
 * {@code id}): {@code None}, {@code True}, o {@code repr} de lista e dict e real pelo {@link ReprDeFloat}.
 */
public final class PythonStr {

	private PythonStr() {
	}

	public static String de(JsonNode valor) {
		if (valor != null && valor.isString()) {
			return valor.asString();
		}
		var saida = new StringBuilder();
		repr(valor, saida);
		return saida.toString();
	}

	private static void repr(JsonNode valor, StringBuilder saida) {
		if (valor == null || valor.isNull() || valor.isMissingNode()) {
			saida.append("None");
		}
		else if (valor.isBoolean()) {
			saida.append(valor.booleanValue() ? "True" : "False");
		}
		else if (valor.isString()) {
			saida.append(PythonTexto.repr(valor.asString()));
		}
		else if (valor.isIntegralNumber()) {
			saida.append(valor.bigIntegerValue());
		}
		else if (valor.isNumber()) {
			double real = valor.doubleValue();
			saida.append(Double.isNaN(real) ? "nan" : Double.isInfinite(real) ? (real > 0 ? "inf" : "-inf") : ReprDeFloat.repr(real));
		}
		else if (valor.isArray()) {
			saida.append('[');
			boolean primeiro = true;
			for (JsonNode item : valor) {
				if (!primeiro) {
					saida.append(", ");
				}
				primeiro = false;
				repr(item, saida);
			}
			saida.append(']');
		}
		else {
			saida.append('{');
			boolean primeiro = true;
			for (var campo : new ArrayList<>(valor.propertyNames())) {
				if (!primeiro) {
					saida.append(", ");
				}
				primeiro = false;
				saida.append(PythonTexto.repr(campo)).append(": ");
				repr(valor.get(campo), saida);
			}
			saida.append('}');
		}
	}
}
