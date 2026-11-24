package br.com.confirmia.assistente.atendimento.envios;

import org.jspecify.annotations.Nullable;

/** O que o trabalhador lê de uma linha de {@code atendimento_envio_lote}: o lote que ele conduz (o texto é o que vai a cada item). */
public record LoteDoEnvio(long id, long numeroId, String texto, int intervaloMinS, int intervaloMaxS, String janelaInicio, String janelaFim,
		String estado, @Nullable String proximoEnvioEm, long falhasSeguidas) {
}
