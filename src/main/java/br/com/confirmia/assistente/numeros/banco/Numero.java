package br.com.confirmia.assistente.numeros.banco;

/** Linha de numero com a contagem de conversas (SELECT_NUMERO do rotas.py, mais o bot_lid, que nunca sai na API). */
public record Numero(long id, String instancia, String apelido, String telefone, String botLid, String status,
		String statusEm, boolean principal, boolean ativo, String destinoTipo, Long destinoId, String destinoModulo,
		long conversas) {
}
