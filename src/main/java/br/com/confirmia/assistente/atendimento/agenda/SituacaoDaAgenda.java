package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * A resposta de {@code GET /api/cliente/agenda/situacao} (AG8, DG8.6): o retrato da agenda de um cliente, que a ficha da equipe lê pelo acesso. Só configuração e contagens, nenhum dado de
 * contato. Com a função desligada só {@code ligada} (falso) vem; o resto some.
 */
@JsonPropertyOrder({"ligada", "agenda_ativa", "modo_ia", "fuso", "servicos", "recursos", "numeros", "grupo_configurado", "confirmacao", "lembrete",
		"lista_de_espera",
		"avisos_ao_dono"})
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SituacaoDaAgenda(boolean ligada, @JsonProperty("agenda_ativa") @Nullable Boolean agendaAtiva, @JsonProperty("modo_ia") @Nullable String modoIa,
		@Nullable String fuso, @Nullable Servicos servicos, @Nullable Recursos recursos, @Nullable Numeros numeros,
		@JsonProperty("grupo_configurado") @Nullable Boolean grupoConfigurado, @Nullable Confirmacao confirmacao, @Nullable Lembrete lembrete,
		@JsonProperty("lista_de_espera") @Nullable Boolean listaDeEspera, @JsonProperty("avisos_ao_dono") @Nullable Boolean avisosAoDono) {

	/** Serviços ativos e, destes, os que a IA pode marcar. */
	public record Servicos(long ativos, @JsonProperty("marcaveis_pela_ia") long marcaveisPelaIa) {
	}

	/** Recursos ativos por tipo. */
	public record Recursos(long profissionais, long salas, long equipamentos) {
	}

	/** Os números do WhatsApp apontados para a agenda. */
	public record Numeros(long total, @JsonProperty("numero_ids") List<Long> numeroIds) {
	}

	public record Confirmacao(boolean ativa, String hora) {
	}

	/** Lembrete: ligado se a agenda tem os minutos de antecedência. */
	public record Lembrete(boolean ativo, @JsonProperty("minutos_antes") @Nullable Integer minutosAntes) {
	}

	static SituacaoDaAgenda desligada() {
		return new SituacaoDaAgenda(false, null, null, null, null, null, null, null, null, null, null, null);
	}
}
