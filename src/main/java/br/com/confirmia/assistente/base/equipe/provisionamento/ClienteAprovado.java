package br.com.confirmia.assistente.base.equipe.provisionamento;

/**
 * Evento síncrono (spec I3): o cadastro do cliente acabou de ser aprovado. Publicado de dentro do cliente (o contexto dele está ligado); quem trata cria o agente dos números que ele
 * já tem a partir do modelo do segmento publicado. {@code segmento} é o nicho da ativação.
 */
public record ClienteAprovado(long clienteId, String segmento) {
}
