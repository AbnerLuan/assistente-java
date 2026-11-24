package br.com.confirmia.assistente.auditoria;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import tools.jackson.databind.JsonNode;

/** Uma linha de {@code painel_auditoria} como o painel a recebe; {@code alvo} é o JSON gravado (ou {@code null} se vazio). */
@JsonPropertyOrder({"id", "usuario_id", "login", "metodo", "rota", "alvo", "status", "criado_em"})
public record ItemDeAuditoria(long id, @JsonProperty("usuario_id") @Nullable Long usuarioId, @Nullable String login,
		@Nullable String metodo, @Nullable String rota, @Nullable JsonNode alvo, int status,
		@JsonProperty("criado_em") @Nullable String criadoEm) {
}
