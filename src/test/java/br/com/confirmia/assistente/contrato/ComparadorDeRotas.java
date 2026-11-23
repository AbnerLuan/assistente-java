package br.com.confirmia.assistente.contrato;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Spec 20 (CA20.3, CA20.4): compara as rotas ("MÉTODO /caminho") que o Java serve com as do contrato. As variáveis de caminho são
 * normalizadas para {@code {}}: o nome delas não faz parte do contrato.
 */
final class ComparadorDeRotas {

	private ComparadorDeRotas() {
	}

	static String normalizar(String rota) {
		return rota.replaceAll("\\{[^}/]*}", "{}");
	}

	/** As diferenças, primeiro as só do Java e depois as só do contrato, cada grupo em ordem alfabética. Vazio = iguais. */
	static List<String> diferencas(Set<String> doJava, Set<String> doContrato) {
		Set<String> java = doJava.stream().map(ComparadorDeRotas::normalizar).collect(Collectors.toCollection(TreeSet::new));
		Set<String> contrato = doContrato.stream().map(ComparadorDeRotas::normalizar).collect(Collectors.toCollection(TreeSet::new));
		var saida = new ArrayList<String>();
		java.stream().filter(r -> !contrato.contains(r)).forEach(r -> saida.add("só no Java: " + r));
		contrato.stream().filter(r -> !java.contains(r)).forEach(r -> saida.add("só no contrato: " + r));
		return saida;
	}
}
