package br.com.confirmia.assistente.central;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.nucleo.PythonTexto;
import tools.jackson.databind.JsonNode;

/** Os valores que o modelo manda, validados com as mesmas mensagens do Python (central.py:310-371 e :697-789). */
final class ValoresDaCentral {

	private static final Pattern NUMERO = Pattern.compile("[0-9]+(\\.[0-9]+)?");
	private static final Pattern CIENTIFICA = Pattern.compile("[+-]?[0-9.,]*[0-9][eE][+-]?[0-9]+");
	private static final Pattern COMPETENCIA = Pattern.compile("[0-9]{4}-(0[1-9]|1[0-2])");
	private static final Pattern DATA_ISO = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
	private static final MathContext QUINZE = new MathContext(15, RoundingMode.HALF_EVEN);
	private static final int LIMITE_FILTRO = 100;

	private ValoresDaCentral() {
	}

	private static String ambiguo(JsonNode valor) {
		return "Valor ambíguo: " + PyValor.repr(valor) + " pode ter separador de milhar ou decimal. Mande como número (1500 ou 1.5) "
				+ "ou com duas casas e sem separador de milhar ('1500.00').";
	}

	private static String semEspacos(String texto) {
		var saida = new StringBuilder();
		texto.codePoints().filter(c -> !PythonTexto.espaco(c)).forEach(saida::appendCodePoint);
		return saida.toString();
	}

	/** Tira os separadores de milhar e deixa o decimal como ponto. */
	static String separar(String texto, JsonNode valor) {
		int virgula = texto.lastIndexOf(',');
		int ponto = texto.lastIndexOf('.');
		if (virgula >= 0 && ponto >= 0) {
			boolean virgulaDecimal = virgula > ponto;
			String milhar = virgulaDecimal ? "." : ",";
			String decimal = virgulaDecimal ? "," : ".";
			return texto.replace(milhar, "").replace(decimal, ".");
		}
		if (virgula < 0 && ponto < 0) {
			return texto;
		}
		char separador = virgula >= 0 ? ',' : '.';
		int contagem = (int) texto.chars().filter(c -> c == separador).count();
		if (contagem > 1) {
			if (separador == ',') {
				throw new ErroCentral(ambiguo(valor));
			}
			return texto.replace(".", "");
		}
		int onde = texto.indexOf(separador);
		String inteiro = texto.substring(0, onde);
		String fracao = texto.substring(onde + 1);
		if (PythonTexto.tamanho(fracao) == 3) {
			String semSinal = inteiro;
			int i = 0;
			while (i < semSinal.length() && (semSinal.charAt(i) == '+' || semSinal.charAt(i) == '-')) {
				i++;
			}
			semSinal = semSinal.substring(i);
			if (!semSinal.isEmpty() && !semSinal.equals("0")) {
				throw new ErroCentral(ambiguo(valor));
			}
		}
		return inteiro + "." + fracao;
	}

	private static ErroCentral naoPositivo(JsonNode valor) {
		return new ErroCentral("Valor " + PyValor.repr(valor) + " inválido: o valor deve ser positivo; use tipo DESPESA/RECEITA.");
	}

	/** Decimal positivo como texto com ponto, como a Central pede ({@code _decimal}). */
	static String decimal(JsonNode valor) {
		if (valor != null && valor.isBoolean()) {
			throw new ErroCentral("Valor numérico inválido: mande um número, não verdadeiro/falso.");
		}
		String texto;
		if (valor != null && valor.isIntegralNumber()) {
			texto = PyValor.inteiroComoTexto(valor.bigIntegerValue());
		}
		else if (valor != null && valor.isNumber()) {
			double real = valor.doubleValue();
			if (Double.isNaN(real) || Double.isInfinite(real)) {
				throw new ErroCentral("Valor numérico inválido.");
			}
			if (real < 0 || (real == 0 && 1 / real < 0)) {
				throw naoPositivo(valor);
			}
			// 15 dígitos: 0.1 + 0.2 volta 0.3, e o Decimal escreve 1e-07 por extenso
			BigDecimal arredondado = new BigDecimal(real).round(QUINZE).stripTrailingZeros();
			texto = arredondado.signum() == 0 ? "0" : arredondado.toPlainString();
		}
		else {
			texto = semEspacos(PyValor.str(valor).replace("R$", ""));
			if (CIENTIFICA.matcher(texto).matches()) {
				throw new ErroCentral("Valor " + PyValor.repr(valor) + " em notação científica: mande o valor por extenso, ex.: 1500.00.");
			}
			texto = separar(texto, valor);
		}
		if (texto.startsWith("-")) {
			throw naoPositivo(valor);
		}
		if (!NUMERO.matcher(texto).matches()) {
			throw new ErroCentral("Valor " + PyValor.repr(valor) + " não é um número. Mande como número (45.9) ou texto ('45.90').");
		}
		if (texto.chars().noneMatch(c -> c >= '1' && c <= '9')) {
			throw naoPositivo(valor);
		}
		return texto;
	}

	/** "45.90", "45,9" e 45.9 viram o mesmo corpo. Só mexe no texto: nunca faz aritmética. */
	static String canonico(String texto) {
		int ponto = texto.indexOf('.');
		String inteiro = ponto < 0 ? texto : texto.substring(0, ponto);
		String fracao = ponto < 0 ? "" : texto.substring(ponto + 1);
		int i = 0;
		while (i < inteiro.length() && inteiro.charAt(i) == '0') {
			i++;
		}
		inteiro = i == inteiro.length() ? "0" : inteiro.substring(i);
		int fim = fracao.length();
		while (fim > 0 && fracao.charAt(fim - 1) == '0') {
			fim--;
		}
		fracao = fracao.substring(0, fim);
		return fracao.isEmpty() ? inteiro : inteiro + "." + fracao;
	}

	static int inteiro(String nome, JsonNode valor, int minimo, int maximo) {
		BigInteger numero = null;
		if (valor == null || valor.isBoolean()) {
			numero = null;
		}
		else if (valor.isIntegralNumber()) {
			numero = valor.bigIntegerValue();
		}
		else if (valor.isNumber()) {
			double real = valor.doubleValue();
			if (!Double.isNaN(real) && !Double.isInfinite(real) && real == Math.rint(real)) {
				numero = new BigDecimal(real).toBigInteger();
			}
		}
		else if (valor.isString()) {
			String aparado = PythonTexto.strip(valor.asString());
			if (!aparado.isEmpty() && aparado.chars().allMatch(c -> c >= '0' && c <= '9')) {
				numero = new BigInteger(aparado);
			}
		}
		if (numero == null || numero.compareTo(BigInteger.valueOf(minimo)) < 0 || numero.compareTo(BigInteger.valueOf(maximo)) > 0) {
			throw new ErroCentral(nome + " inválido (" + PyValor.repr(valor) + "): use um número inteiro de " + minimo + " a " + maximo + ".");
		}
		return numero.intValueExact();
	}

	static boolean competenciaValida(String texto) {
		return COMPETENCIA.matcher(texto).matches();
	}

	static String competencia(JsonNode valor) {
		String texto = valor != null && valor.isString() ? PythonTexto.strip(valor.asString()) : "";
		if (!COMPETENCIA.matcher(texto).matches()) {
			throw new ErroCentral("Competência inválida (" + PyValor.repr(valor)
					+ "): use AAAA-MM, com o mês de 01 a 12 (ex.: 2026-03).");
		}
		return texto;
	}

	static String dataIso(JsonNode valor) {
		String texto = valor != null && valor.isString() ? PythonTexto.strip(valor.asString()) : "";
		boolean valida = false;
		if (DATA_ISO.matcher(texto).matches()) {
			try {
				int ano = Integer.parseInt(texto.substring(0, 4));
				LocalDate.of(ano, Integer.parseInt(texto.substring(5, 7)), Integer.parseInt(texto.substring(8, 10)));
				valida = ano >= 1;
			}
			catch (DateTimeException invalida) {
				valida = false;
			}
		}
		if (!valida) {
			throw new ErroCentral("Data inválida (" + PyValor.repr(valor) + "): use AAAA-MM-DD, uma data que exista (ex.: 2026-03-15).");
		}
		return texto;
	}

	static String tipo(JsonNode valor) {
		String texto = valor != null && valor.isString() ? PythonTexto.strip(valor.asString()).toUpperCase(Locale.ROOT) : "";
		if (!texto.equals("DESPESA") && !texto.equals("RECEITA")) {
			throw new ErroCentral("Tipo inválido (" + PyValor.repr(valor) + "): use DESPESA ou RECEITA.");
		}
		return texto;
	}

	static String filtro(String nome, JsonNode valor) {
		if (valor == null || !valor.isString()) {
			throw new ErroCentral(nome + " inválida: mande um texto.");
		}
		String texto = PythonTexto.strip(valor.asString());
		if (PythonTexto.linhas(texto).size() > 1) {
			throw new ErroCentral(nome + " inválida: mande numa linha só, sem quebra de linha.");
		}
		if (PythonTexto.tamanho(texto) > LIMITE_FILTRO) {
			throw new ErroCentral(nome + " inválida: no máximo " + LIMITE_FILTRO + " caracteres.");
		}
		return texto;
	}

	/** Só os informados vão na query, já validados, na ordem em que a função os recebe; texto vazio é omitido. */
	static Map<String, String> parametros(Map<String, JsonNode> valores) {
		var params = new LinkedHashMap<String, String>();
		for (var entrada : valores.entrySet()) {
			JsonNode valor = entrada.getValue();
			if (valor == null || valor.isNull() || (valor.isString() && PythonTexto.strip(valor.asString()).isEmpty())) {
				continue;
			}
			String nome = entrada.getKey();
			params.put(nome, switch (nome) {
				case "competencia" -> competencia(valor);
				case "ano" -> String.valueOf(inteiro("Ano", valor, 2000, 2100));
				case "mes" -> String.valueOf(inteiro("Mês", valor, 1, 12));
				case "data" -> dataIso(valor);
				case "tipo" -> tipo(valor);
				case "limite" -> String.valueOf(inteiro("Limite", valor, 1, 50));
				case "busca" -> filtro("Busca", valor);
				case "categoria" -> filtro("Categoria", valor);
				default -> throw new IllegalArgumentException(nome);
			});
		}
		return params;
	}
}
