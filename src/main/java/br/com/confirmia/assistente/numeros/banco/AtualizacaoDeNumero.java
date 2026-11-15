package br.com.confirmia.assistente.numeros.banco;

/**
 * Campos do PATCH. Em destino, valor null com enviado limpa as 3 colunas; em botLid, o valor já vem normalizado
 * (Lids.normalizarLid), e null tira o LID. apelido e ativo enviados nunca são null (a validação do corpo já recusou).
 */
public record AtualizacaoDeNumero(Campo<String> apelido, Campo<Boolean> ativo, Campo<Destino> destino,
		Campo<String> botLid) {
}
