package br.com.confirmia.assistente.atendimento;

import java.util.Map;

/** O pedido aberto no passo 1: o id da linha de {@code atendimento_pedido} e o request ao provedor. */
record Preparado(long pedidoDbId, Map<String, Object> requisicao) {
}
