package br.com.confirmia.assistente.agentes;

import tools.jackson.databind.JsonNode;

/**
 * Uma ferramenta que roda aqui (EXECUTORES do agentes.py): recebe a conversa da mensagem antes dos argumentos do modelo. Nenhum
 * argumento escolhe conversa, jid ou número (garantia 3). Exceção vira {@code tool_result} de erro com a mensagem dela.
 */
@FunctionalInterface
public interface ExecutorDeFerramenta {

	String executar(DadosDaConversa conversa, JsonNode entrada) throws Exception;
}
