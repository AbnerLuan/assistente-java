package br.com.confirmia.assistente.painel;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** O corpo de {@code GET /api/opcoes}: os modelos, as ferramentas do perfil e os tipos de destino do perfil. */
public record OpcoesSaida(List<Modelo> modelos, List<String> ferramentas, @JsonProperty("tipos_destino") List<String> tiposDestino) {
}
