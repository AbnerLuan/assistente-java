package br.com.confirmia.assistente.numeros;

/**
 * Evento síncrono (spec 23b, D3): um número do ATENDIMENTO acabou de ser criado. Quem trata roda na mesma thread e na mesma transação
 * (se houver) de quem publicou; o módulo {@code atendimento} cria a configuração do número.
 */
public record NumeroCriado(long numeroId) {
}
