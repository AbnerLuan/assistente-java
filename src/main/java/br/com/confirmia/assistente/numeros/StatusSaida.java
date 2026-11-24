package br.com.confirmia.assistente.numeros;

import com.fasterxml.jackson.annotation.JsonProperty;

/** A resposta de /status. */
public record StatusSaida(String status, String telefone, @JsonProperty("status_em") String statusEm) {
}
