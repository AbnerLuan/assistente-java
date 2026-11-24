package br.com.confirmia.assistente.numeros;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração dos Números: a Evolution ({@code assistente.evolution-url} e {@code assistente.evolution-key}), a URL que a Evolution usa
 * para chamar este bot ({@code assistente.bot-url-interna-url}), o healthchecks ({@code assistente.hc-numeros-url}) e a chave que liga as
 * tarefas de fundo ({@code assistente.numeros.tarefas-de-fundo}). Os padrões são os que sempre valeram; não é preciso configurar nada.
 * As URLs saem daqui sem a barra final (as de bot e healthchecks, também sem espaços nas pontas).
 */
@ConfigurationProperties("assistente")
public record NumerosProperties(@DefaultValue("") String evolutionUrl, @DefaultValue("") String evolutionKey,
		@DefaultValue("") String botUrlInternaUrl, @DefaultValue("") String hcNumerosUrl, @DefaultValue Numeros numeros) {

	/**
	 * O binder deixa passar um {@code ${VARIAVEL}} sem valor como texto literal; o {@code @Value} de antes derrubava a subida. Sem
	 * EVOLUTION_URL ou EVOLUTION_KEY a subida continua falhando (o valor nunca entra na mensagem).
	 */
	public NumerosProperties {
		exigirResolvida("assistente.evolution-url", evolutionUrl);
		exigirResolvida("assistente.evolution-key", evolutionKey);
	}

	private static void exigirResolvida(String chave, String valor) {
		if (valor.contains("${")) {
			throw new IllegalStateException(chave + " sem valor: defina a variável de ambiente que ela referencia");
		}
	}

	public record Numeros(@DefaultValue("true") boolean tarefasDeFundo) {
	}

	/** A URL da Evolution sem as barras finais. */
	public String urlDaEvolution() {
		return semBarraFinal(evolutionUrl);
	}

	/** A URL do bot para a Evolution, sem espaços nem barras finais. */
	public String urlDoBot() {
		return semBarraFinal(botUrlInternaUrl.strip());
	}

	/** A URL do healthchecks, sem espaços nem barras finais. */
	public String urlDoHealthchecks() {
		return semBarraFinal(hcNumerosUrl.strip());
	}

	public boolean tarefasDeFundo() {
		return numeros.tarefasDeFundo();
	}

	private static String semBarraFinal(String url) {
		return url.replaceAll("/+$", "");
	}
}
