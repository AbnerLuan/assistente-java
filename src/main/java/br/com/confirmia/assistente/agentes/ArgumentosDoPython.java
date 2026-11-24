package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;

/**
 * A chamada {@code f(conversa, **entrada)} do Python (agentes.py:515): o que o interpretador diria de um argumento a mais, de
 * um que falta ou de {@code conversa} repetido. A ordem é a do CPython: cada chave do JSON, na ordem, antes dos que faltam.
 * Nenhum argumento do modelo escolhe a conversa (garantia 3): {@code conversa} no JSON é erro, nunca valor.
 */
public final class ArgumentosDoPython {

	/** Um parâmetro depois de {@code conversa}; {@code obrigatorio} é o que não tem valor padrão. */
	public record Parametro(String nome, boolean obrigatorio) {
	}

	private ArgumentosDoPython() {
	}

	public static Parametro obrigatorio(String nome) {
		return new Parametro(nome, true);
	}

	public static Parametro opcional(String nome) {
		return new Parametro(nome, false);
	}

	/** Os argumentos nomeados, na ordem dos parâmetros; lança com a mensagem do Python se a chamada não valeria. */
	public static Map<String, JsonNode> vincular(String funcao, List<Parametro> parametros, JsonNode entrada) {
		if (entrada == null || !entrada.isObject()) {
			throw new IllegalArgumentException("agentes." + funcao + "() argument after ** must be a mapping, not " + tipo(entrada));
		}
		for (String chave : entrada.propertyNames()) {
			if (chave.equals("conversa")) {
				throw new IllegalArgumentException(funcao + "() got multiple values for argument 'conversa'");
			}
			if (parametros.stream().noneMatch(p -> p.nome().equals(chave))) {
				String sugestao = sugestao(chave, parametros);
				throw new IllegalArgumentException(funcao + "() got an unexpected keyword argument " + PythonTexto.repr(chave)
						+ (sugestao == null ? "" : ". Did you mean " + PythonTexto.repr(sugestao) + "?"));
			}
		}
		var faltam = new ArrayList<String>();
		var saida = new LinkedHashMap<String, JsonNode>();
		for (Parametro p : parametros) {
			if (entrada.has(p.nome())) {
				saida.put(p.nome(), entrada.get(p.nome()));
			}
			else if (p.obrigatorio()) {
				faltam.add(PythonTexto.repr(p.nome()));
			}
		}
		if (!faltam.isEmpty()) {
			throw new IllegalArgumentException(funcao + "() missing " + faltam.size() + " required positional argument"
					+ (faltam.size() == 1 ? "" : "s") + ": " + juntar(faltam));
		}
		return saida;
	}

	private static final int CUSTO_DE_MOVER = 2;
	private static final int CUSTO_DE_CAIXA = 1;
	private static final int TAMANHO_MAXIMO = 40;

	/**
	 * O {@code _Py_CalculateSuggestion} do Python 3.13 (o "Did you mean" do argumento inesperado): entre os nomes que a função
	 * aceita por nome ({@code conversa} e os parâmetros), o de menor distância de edição, se no máximo um terço dos caracteres
	 * mudar; empate fica com o primeiro.
	 */
	static String sugestao(String chave, List<Parametro> parametros) {
		var candidatos = new ArrayList<String>();
		candidatos.add("conversa");
		parametros.forEach(p -> candidatos.add(p.nome()));
		byte[] nome = chave.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		String escolhido = null;
		long melhor = Long.MAX_VALUE;
		for (String candidato : candidatos) {
			if (candidato.equals(chave)) {
				continue;
			}
			byte[] item = candidato.getBytes(java.nio.charset.StandardCharsets.UTF_8);
			long maximo = (long) (nome.length + item.length + 3) * CUSTO_DE_MOVER / 6;
			maximo = Math.min(maximo, melhor - 1);
			long distancia = distancia(nome, item, maximo);
			if (distancia > maximo) {
				continue;
			}
			if (escolhido == null || distancia < melhor) {
				escolhido = candidato;
				melhor = distancia;
			}
		}
		return escolhido;
	}

	private static int custoDeTroca(byte a, byte b) {
		if (a == b) {
			return 0;
		}
		return Character.toLowerCase((char) (a & 0xFF)) == Character.toLowerCase((char) (b & 0xFF)) && a < 0x80 && b < 0x80
				? CUSTO_DE_CAIXA : CUSTO_DE_MOVER;
	}

	private static long distancia(byte[] a, byte[] b, long maximo) {
		int inicio = 0;
		int fimA = a.length;
		int fimB = b.length;
		while (inicio < fimA && inicio < fimB && a[inicio] == b[inicio]) {
			inicio++;
		}
		while (fimA > inicio && fimB > inicio && a[fimA - 1] == b[fimB - 1]) {
			fimA--;
			fimB--;
		}
		byte[] x = java.util.Arrays.copyOfRange(a, inicio, fimA);
		byte[] y = java.util.Arrays.copyOfRange(b, inicio, fimB);
		if (x.length == 0 || y.length == 0) {
			return (long) (x.length + y.length) * CUSTO_DE_MOVER;
		}
		if (x.length > TAMANHO_MAXIMO || y.length > TAMANHO_MAXIMO) {
			return maximo + 1;
		}
		if (y.length < x.length) {
			byte[] t = x;
			x = y;
			y = t;
		}
		if ((long) (y.length - x.length) * CUSTO_DE_MOVER > maximo) {
			return maximo + 1;
		}
		long[] linha = new long[x.length];
		for (int i = 0; i < x.length; i++) {
			linha[i] = (long) (i + 1) * CUSTO_DE_MOVER;
		}
		long resultado = 0;
		for (int j = 0; j < y.length; j++) {
			byte codigo = y[j];
			long distanciaAnterior = resultado = (long) j * CUSTO_DE_MOVER;
			long minimo = Long.MAX_VALUE;
			for (int i = 0; i < x.length; i++) {
				long troca = distanciaAnterior + custoDeTroca(codigo, x[i]);
				distanciaAnterior = linha[i];
				long inserirApagar = Math.min(resultado, distanciaAnterior) + CUSTO_DE_MOVER;
				resultado = Math.min(inserirApagar, troca);
				linha[i] = resultado;
				if (resultado < minimo) {
					minimo = resultado;
				}
			}
			if (minimo > maximo) {
				return maximo + 1;
			}
		}
		return resultado;
	}

	/** {@code 'a'}, {@code 'a' and 'b'}, {@code 'a', 'b', and 'c'}, como o CPython junta os nomes. */
	private static String juntar(List<String> nomes) {
		int n = nomes.size();
		if (n == 1) {
			return nomes.get(0);
		}
		if (n == 2) {
			return nomes.get(0) + " and " + nomes.get(1);
		}
		return String.join(", ", nomes.subList(0, n - 1)) + ", and " + nomes.get(n - 1);
	}

	/** O {@code type(x).__name__} de um valor JSON. */
	public static String tipo(JsonNode valor) {
		if (valor == null || valor.isNull() || valor.isMissingNode()) {
			return "NoneType";
		}
		if (valor.isArray()) {
			return "list";
		}
		if (valor.isObject()) {
			return "dict";
		}
		if (valor.isBoolean()) {
			return "bool";
		}
		if (valor.isString()) {
			return "str";
		}
		return valor.isIntegralNumber() ? "int" : "float";
	}
}
