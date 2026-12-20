package br.com.confirmia.assistente.arquitetura;

import java.util.Map;

/**
 * As chaves únicas de tabela de negócio que seguem globais, de propósito, cada uma com o motivo (spec F2, D7). Formato: {@code tabela(coluna, ...)}.
 * Qualquer outra chave única de tabela de negócio tem {@code tenant_id}, é o {@code id} ou deriva de uma chave estrangeira composta.
 */
final class ChavesGlobais {

	static final Map<String, String> MOTIVOS = Map.of(
			"numero(instancia)", "o nome da instância na Evolution é global e resolve o webhook",
			"numero(meta_phone_number_id)", "o phone_number_id da Meta é global e resolve o webhook da Meta",
			"painel_usuario(login)", "o login é a identidade e resolve o cliente",
			"identidade_do_usuario(tipo, valor)", "o e-mail verificado (e o sub do Google) é único no banco todo e resolve o cliente (D4)",
			"atendimento_pedido(pedido_id)", "UUID gerado aqui",
			"atendimento_comando(id_pedido)", "UUID gerado aqui");

	private ChavesGlobais() {
	}
}
