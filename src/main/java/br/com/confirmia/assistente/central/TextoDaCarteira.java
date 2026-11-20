package br.com.confirmia.assistente.central;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** O texto da carteira que o modelo lê (central.py:613-680), com {@code _reais} e {@code _pct} do f-string do Python. */
final class TextoDaCarteira {

	private TextoDaCarteira() {
	}

	/** {@code float(valor)} de int ou float (não booleano); null para o resto. O int grande demais é o OverflowError. */
	static Double numero(Object valor) {
		if (valor instanceof Double d) {
			return d;
		}
		if (valor instanceof BigInteger inteiro) {
			double real = inteiro.doubleValue();
			if (Double.isInfinite(real)) {
				throw new ArithmeticException("int too large to convert to float");
			}
			return real;
		}
		return null;
	}

	private static boolean negativo(double n) {
		return n < 0 || (n == 0 && 1 / n < 0);
	}

	static String reais(Object valor) {
		Double n = numero(valor);
		if (n == null || n.isNaN() || n.isInfinite()) {
			return "?";
		}
		String plano = new BigDecimal(Math.abs(n)).setScale(2, RoundingMode.HALF_EVEN).toPlainString();
		int ponto = plano.indexOf('.');
		String inteiro = plano.substring(0, ponto);
		var agrupado = new StringBuilder();
		for (int i = 0; i < inteiro.length(); i++) {
			if (i > 0 && (inteiro.length() - i) % 3 == 0) {
				agrupado.append('.');
			}
			agrupado.append(inteiro.charAt(i));
		}
		return "R$ " + (negativo(n) ? "-" : "") + agrupado + "," + plano.substring(ponto + 1);
	}

	static String pct(Object fracao) {
		Double n = numero(fracao);
		if (n == null || n.isNaN() || n.isInfinite()) {
			return "?";
		}
		double cem = n * 100;
		if (Double.isInfinite(cem)) {
			return (cem > 0 ? "inf" : "-inf") + "%";
		}
		String plano = new BigDecimal(Math.abs(cem)).setScale(1, RoundingMode.HALF_EVEN).toPlainString();
		return (negativo(cem) ? "-" : "") + plano.replace('.', ',') + "%";
	}

	static String de(Map<String, Object> corpo) {
		var linhas = new ArrayList<String>();
		String texto = PyValor.texto(corpo.get("texto"));
		linhas.add(!texto.isEmpty() ? texto : "Patrimônio: " + reais(corpo.get("patrimonio")));
		String data = PyValor.texto(corpo.get("data"));
		linhas.add("\nDados (" + (data.isEmpty() ? "hoje" : data) + "): patrimônio " + reais(corpo.get("patrimonio")) + ", custo "
				+ reais(corpo.get("custo")) + ", resultado " + reais(corpo.get("resultado")) + " (" + pct(corpo.get("resultadoPct")) + ")");
		if (numero(corpo.get("desdeUltimoSnapshot")) != null) {
			String dataSnapshot = PyValor.texto(corpo.get("dataUltimoSnapshot"));
			linhas.add("Desde o último fechamento (" + (dataSnapshot.isEmpty() ? "?" : dataSnapshot) + "): "
					+ reais(corpo.get("desdeUltimoSnapshot")));
		}
		var classes = mapas(corpo.get("classes"));
		if (!classes.isEmpty()) {
			linhas.add("Classes (atual / meta / desvio):");
			for (var c : classes) {
				linhas.add("- " + PyValor.str(c.get("classe")) + ": " + reais(c.get("valor")) + ", " + pct(c.get("percentual")) + " / "
						+ pct(c.get("meta")) + " / " + pct(c.get("desvio")));
			}
		}
		var ativos = mapas(corpo.get("ativos"));
		var desatualizados = new TreeSet<>(PyValor.POR_PONTO_DE_CODIGO);
		desatualizados.addAll(PyValor.nomes(corpo.get("desatualizados")));
		if (!ativos.isEmpty()) {
			linhas.add("Ativos:");
			for (var a : ativos) {
				String codigo = PyValor.texto(a.get("codigo"));
				if (codigo.isEmpty()) {
					codigo = "?";
				}
				String nome = PyValor.texto(a.get("nome"));
				nome = !nome.isEmpty() && !nome.equals(codigo) ? " (" + nome + ")" : "";
				String preco = "";
				if (numero(a.get("preco")) != null) {
					preco = ", preço " + reais(a.get("preco"));
					if (!PyValor.texto(a.get("dataPreco")).isEmpty()) {
						preco += " em " + PyValor.str(a.get("dataPreco"));
					}
				}
				boolean velho = Boolean.TRUE.equals(a.get("cotacaoDesatualizada")) || desatualizados.contains(codigo);
				linhas.add("- " + codigo + nome + ", " + PyValor.str(a.get("classe")) + ": " + reais(a.get("valor")) + ", resultado "
						+ reais(a.get("resultado")) + " (" + pct(a.get("resultadoPct")) + ")" + preco
						+ (velho ? " [cotação desatualizada]" : ""));
				if (velho && !codigo.equals("?")) {
					desatualizados.add(codigo);
				}
			}
		}
		var atualizacao = PyValor.mapa(corpo.get("atualizacao"));
		var falhas = PyValor.nomes(atualizacao.get("falhas"));
		boolean semToken = Boolean.TRUE.equals(atualizacao.get("semTokenBrapi"));
		if (!desatualizados.isEmpty() || !falhas.isEmpty() || semToken) {
			var partes = new ArrayList<String>();
			if (!desatualizados.isEmpty()) {
				partes.add("cotação desatualizada em " + String.join(", ", desatualizados));
			}
			if (!falhas.isEmpty()) {
				partes.add("falhou a atualização de " + String.join(", ", falhas));
			}
			if (semToken) {
				partes.add("a Central está sem token da Brapi para buscar cotações");
			}
			linhas.add("Atenção, avise o usuário: " + String.join("; ", partes)
					+ ". Esses valores podem não refletir o preço de agora.");
		}
		return String.join("\n", linhas);
	}

	private static List<Map<String, Object>> mapas(Object valor) {
		var saida = new ArrayList<Map<String, Object>>();
		for (Object item : PyValor.lista(valor)) {
			if (item instanceof Map<?, ?>) {
				saida.add(PyValor.mapa(item));
			}
		}
		return saida;
	}
}
