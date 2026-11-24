package br.com.confirmia.assistente.conversas;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** O detalhe da conversa: os campos de {@link ConversaSaida} no mesmo nível, mais o gasto de hoje e do mês (só o da própria conversa). */
public record DetalheDaConversa(@JsonUnwrapped ConversaSaida conversa, @JsonProperty("custo_hoje") double custoHoje,
		@JsonProperty("custo_mes") double custoMes) {
}
