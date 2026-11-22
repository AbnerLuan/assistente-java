package br.com.confirmia.assistente.atendimento.indicadores;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.nucleo.ArredondamentoDoPython;

/**
 * Mediana e p90 dos indicadores (indicadores.py:113-131 e :537-541), com a mesma ordem de operações em {@code double} do Python
 * (D6 da spec 15): interpolação linear entre as amostras ordenadas, nunca média.
 */
public final class Estatistica {

	public record Tempos(Double medianaS, Double p90S, int amostras) {

		/** O dict do Python, na ordem das chaves. */
		Map<String, Object> paraMapa() {
			var m = new LinkedHashMap<String, Object>();
			m.put("mediana_s", medianaS);
			m.put("p90_s", p90S);
			m.put("amostras", amostras);
			return m;
		}
	}

	public record TemposMs(Long mediana, Long p90, int amostras) {

		Map<String, Object> paraMapa() {
			var m = new LinkedHashMap<String, Object>();
			m.put("mediana", mediana);
			m.put("p90", p90);
			m.put("amostras", amostras);
			return m;
		}
	}

	private Estatistica() {
	}

	/** {@code percentil}: {@code null} sem amostras; não muta a entrada. */
	public static Double percentil(List<Double> valores, double p) {
		if (valores.isEmpty()) {
			return null;
		}
		var o = new ArrayList<>(valores);
		Collections.sort(o);
		double posicao = (o.size() - 1) * p;
		int baixo = (int) posicao;
		int alto = Math.min(baixo + 1, o.size() - 1);
		return o.get(baixo) + (o.get(alto) - o.get(baixo)) * (posicao - baixo);
	}

	/** {@code statistics.median}: o do meio, ou {@code (a + b) / 2}. */
	static Double mediana(List<Double> valores) {
		if (valores.isEmpty()) {
			return null;
		}
		var o = new ArrayList<>(valores);
		Collections.sort(o);
		int n = o.size();
		return n % 2 == 1 ? o.get(n / 2) : (o.get(n / 2 - 1) + o.get(n / 2)) / 2;
	}

	/** {@code tempos}: mediana e p90 com {@code round(x, 1)}. */
	public static Tempos tempos(List<Double> valores) {
		Double mediana = mediana(valores);
		Double p90 = percentil(valores, 0.9);
		return new Tempos(mediana == null ? null : ArredondamentoDoPython.round(mediana, 1),
				p90 == null ? null : ArredondamentoDoPython.round(p90, 1), valores.size());
	}

	/** {@code _tempos_ms}: mediana e p90 inteiros, com o {@code round(x)} meio-par do Python. */
	public static TemposMs temposMs(List<Long> valores) {
		var doubles = new ArrayList<Double>(valores.size());
		for (Long v : valores) {
			doubles.add(v.doubleValue());
		}
		Double mediana = mediana(doubles);
		Double p90 = percentil(doubles, 0.9);
		return new TemposMs(mediana == null ? null : ArredondamentoDoPython.inteiro(mediana),
				p90 == null ? null : ArredondamentoDoPython.inteiro(p90), valores.size());
	}
}
