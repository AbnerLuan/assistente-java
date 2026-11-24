package br.com.confirmia.assistente.conversas;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * A conversa como o painel a recebe: as colunas de {@code conversa} (sem o texto do {@code resumo}, que tem rota própria), mais o
 * apelido do número e o nome do destino. Os campos internos (cortes da janela e do resumo, limite avisado) continuam saindo.
 * {@code autorizada} e {@code responder_sempre} são booleanos (o SQLite guarda 0/1).
 */
@JsonPropertyOrder({"id", "numero_id", "jid", "apelido", "tipo_jid", "destino_tipo", "destino_id", "destino_modulo", "autorizada",
		"responder_sempre", "contexto_desde_id", "extraido_ate_id", "criada_em", "ultima_mensagem_em", "limite_diario_usd",
		"limite_avisado_em", "janela_desde_id", "resumo_atualizado_em", "resumo_versao", "numero_apelido", "destino_nome"})
public record ConversaSaida(long id, @JsonProperty("numero_id") long numeroId, String jid, @Nullable String apelido,
		@JsonProperty("tipo_jid") String tipoJid, @JsonProperty("destino_tipo") @Nullable String destinoTipo,
		@JsonProperty("destino_id") @Nullable Long destinoId, @JsonProperty("destino_modulo") @Nullable String destinoModulo,
		boolean autorizada, @JsonProperty("responder_sempre") boolean responderSempre,
		@JsonProperty("contexto_desde_id") long contextoDesdeId, @JsonProperty("extraido_ate_id") long extraidoAteId,
		@JsonProperty("criada_em") String criadaEm, @JsonProperty("ultima_mensagem_em") @Nullable String ultimaMensagemEm,
		@JsonProperty("limite_diario_usd") @Nullable Double limiteDiarioUsd,
		@JsonProperty("limite_avisado_em") @Nullable String limiteAvisadoEm, @JsonProperty("janela_desde_id") long janelaDesdeId,
		@JsonProperty("resumo_atualizado_em") @Nullable String resumoAtualizadoEm, @JsonProperty("resumo_versao") long resumoVersao,
		@JsonProperty("numero_apelido") @Nullable String numeroApelido, @JsonProperty("destino_nome") @Nullable String destinoNome) {
}
