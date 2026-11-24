package br.com.confirmia.assistente.canal;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração do canal: a Evolution ({@code assistente.evolution-url} e {@code assistente.evolution-key}) e os prazos de cada
 * tipo de pedido ({@code assistente.canal.prazos.*}). Os padrões são os que sempre valeram; não é preciso configurar nada.
 */
@ConfigurationProperties("assistente")
record CanalProperties(@DefaultValue("") String evolutionUrl, @DefaultValue("") String evolutionKey,
		@DefaultValue Canal canal) {

	record Canal(@DefaultValue Prazos prazos) {
	}

	/** Prazo de conexão e de leitura de cada cliente HTTP. */
	record Prazos(@DefaultValue("15s") Duration envio, @DefaultValue("30s") Duration midia,
			@DefaultValue("13s") Duration presenca, @DefaultValue("10s") Duration instancias) {
	}

	/** Os valores de sempre, para quem monta o canal sem o contexto do Spring. */
	static CanalProperties padrao(String url, String chave) {
		return new CanalProperties(url, chave, new Canal(new Prazos(Duration.ofSeconds(15), Duration.ofSeconds(30),
				Duration.ofSeconds(13), Duration.ofSeconds(10))));
	}
}
