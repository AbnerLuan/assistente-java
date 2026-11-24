package br.com.confirmia.assistente.atendimento.envios;

/** O que o trabalhador lê de uma linha de {@code atendimento_envio_item}: o item pendente que vai sair agora. */
public record ItemDoEnvio(long id, long loteId, String telefone) {
}
