package br.com.confirmia.assistente.atendimento;

/** O pedido aberto no passo 1: o id da linha de {@code atendimento_pedido} e o pedido ao provedor. */
record Preparado(long pedidoDbId, PedidoAoProvedor pedido) implements Preparacao {
}
