package br.com.confirmia.assistente.base.equipe;

/**
 * Evento síncrono (spec AG1, DA4): a equipe acabou de gravar uma mudança de função extra de um cliente. Publicado por {@link FuncoesDosClientes#mudar} depois de sair da camada da equipe e
 * da transação dela; {@code base.equipe} não depende de módulo de negócio, e quem precisa reagir (a agenda ao ligar) ouve o evento. Uma falha de quem ouve não desfaz a linha do histórico.
 */
public record FuncaoDoClienteMudou(long clienteId, String funcao, boolean ligada) {
}
