package br.com.confirmia.assistente.agentes;

import java.net.URI;
import java.util.Set;

import org.springframework.core.env.Environment;

/**
 * A trava absoluta da D15: no profile de teste ({@code assistente.sem-rede=true}) a URL da Anthropic e a do transcritor só podem
 * apontar para o loopback; qualquer outra derruba a subida, com o nome da propriedade na mensagem (nunca o valor da chave).
 */
public final class TravaDeRede {

	private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "localhost");

	private TravaDeRede() {
	}

	public static void conferir(String propriedade, String url, Environment ambiente) {
		if (url == null || url.isBlank() || !ambiente.getProperty("assistente.sem-rede", Boolean.class, false)) {
			return;
		}
		String host;
		try {
			host = URI.create(url.strip()).getHost();
		}
		catch (IllegalArgumentException malformada) {
			host = null;
		}
		if (host == null || !LOOPBACK.contains(host)) {
			throw new IllegalStateException(propriedade + " fora do loopback no profile de teste (assistente.sem-rede): nenhum teste "
					+ "fala com a rede de verdade");
		}
	}
}
