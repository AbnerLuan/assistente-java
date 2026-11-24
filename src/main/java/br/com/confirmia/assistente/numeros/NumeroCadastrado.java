package br.com.confirmia.assistente.numeros;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** A resposta do cadastro: o número e se o webhook da Evolution ficou sincronizado. */
public record NumeroCadastrado(@JsonUnwrapped NumeroSaida numero, @JsonProperty("webhook_sincronizado") boolean webhookSincronizado) {
}
