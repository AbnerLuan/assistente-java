package br.com.confirmia.assistente.base.cliente;

import java.util.Map;
import java.util.Optional;

/**
 * Um item do {@code menu} de {@code GET /api/cliente/painel} que um módulo acrescenta sem o painel depender dele (a agenda não pode ser alcançada pelo {@code cliente}: ela alcança {@code numeros},
 * que alcança o {@code cliente}). Recebe as funções da pessoa (função -> nível) e devolve o id do item, ou vazio se ela não o vê.
 */
public interface ItemDoMenuDoCliente {

	Optional<String> item(Map<String, String> funcoes);
}
