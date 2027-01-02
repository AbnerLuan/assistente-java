package br.com.confirmia.assistente.atendimento;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Os números em teste, que só respondem a alguns telefones (spec RT): {@code assistente.resposta-restrita.*}. Vazia, nada muda. O texto é uma lista
 * separada por vírgula de {@code <id do número>:<telefone com DDI>}; o mesmo número pode aparecer mais de uma vez. Texto fora do formato derruba a
 * subida: uma trava mal escrita não pode virar "responde a todos". A mensagem do erro não mostra o telefone.
 *
 * @param telefones a lista, por exemplo {@code 3:5511999998888,3:5511999997777}
 */
@ConfigurationProperties("assistente.resposta-restrita")
public record PropriedadesDaRespostaRestrita(@DefaultValue("") String telefones) {

	/** Os telefones liberados de cada número restrito, normalizados. Número ausente do mapa responde a todos. */
	Map<Long, Set<String>> porNumero() {
		var saida = new HashMap<Long, Set<String>>();
		if (telefones.isBlank()) {
			return saida;
		}
		String[] itens = telefones.split(",", -1);
		for (int i = 0; i < itens.length; i++) {
			String[] partes = itens[i].strip().split(":", -1);
			if (partes.length != 2 || !partes[0].matches("[0-9]{1,18}") || !partes[1].matches("[0-9]{12,15}")) {
				throw new IllegalStateException(
						"assistente.resposta-restrita.telefones: item " + (i + 1) + " fora do formato <id do número>:<telefone com DDI>");
			}
			saida.computeIfAbsent(Long.valueOf(partes[0]), n -> new HashSet<>()).add(partes[1]);
		}
		return saida;
	}
}
