package br.com.confirmia.assistente.central;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Os prazos e a chave de ligar a rotina da Central ({@code assistente.central.*}). Todos têm padrão; nenhum é obrigatório. A URL, o
 * token e o número da Central ({@code CENTRAL_URL/TOKEN/NUMERO}) continuam lidos por {@code Segredos}: a variável de ambiente crua
 * vale mais que a propriedade, e a rotina confere as três na subida.
 */
@ConfigurationProperties("assistente.central")
public record CentralProperties(@DefaultValue("10s") Duration timeout, @DefaultValue("true") boolean tarefasDeFundo,
		@DefaultValue("60s") Duration intervaloDasVoltas, @DefaultValue("20s") Duration prazoNoDesligamento) {
}
