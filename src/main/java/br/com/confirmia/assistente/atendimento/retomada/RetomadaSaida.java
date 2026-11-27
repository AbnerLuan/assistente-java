package br.com.confirmia.assistente.atendimento.retomada;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** A resposta de {@code GET/PUT /api/atendimento/numeros/{n}/retomada} (a ordem dos campos é a do contrato e do golden). */
@JsonPropertyOrder({"ligada", "tentativas", "janela_inicio", "janela_fim", "dias_da_semana", "pausada_por"})
public record RetomadaSaida(@JsonProperty("ligada") boolean ligada, @JsonProperty("tentativas") List<Tentativa> tentativas,
		@JsonProperty("janela_inicio") String janelaInicio, @JsonProperty("janela_fim") String janelaFim,
		@JsonProperty("dias_da_semana") List<String> diasDaSemana, @JsonProperty("pausada_por") @Nullable String pausadaPor) {

	/** Uma tentativa na resposta: {@code apos_dias} e {@code texto}. */
	@JsonPropertyOrder({"apos_dias", "texto"})
	public record Tentativa(@JsonProperty("apos_dias") int aposDias, @JsonProperty("texto") String texto) {
	}

	static RetomadaSaida de(ConfigDaRetomada config) {
		return new RetomadaSaida(config.ligada(), config.tentativas().stream().map(t -> new Tentativa(t.aposDias(), t.texto())).toList(),
				config.janelaInicio(), config.janelaFim(), config.diasDaSemana(), config.pausadaPor());
	}
}
