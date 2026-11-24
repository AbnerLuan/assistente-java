package br.com.confirmia.assistente.numeros;

import com.fasterxml.jackson.annotation.JsonProperty;

/** O QR para o painel: a imagem (data URL) e quando vence, em hora local, sem fuso, em segundos. */
public record QrCodigo(String base64, @JsonProperty("expira_em") String expiraEm) {
}
