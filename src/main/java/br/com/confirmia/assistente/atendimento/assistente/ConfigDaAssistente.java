package br.com.confirmia.assistente.atendimento.assistente;

/**
 * Os valores CRUS da configuração da assistente técnica (spec 17, D5): a chave pode ser nula, vazia ou só espaço, e o modelo vem como
 * está. O {@code strip}, o modelo padrão e o {@code configurada()} são da {@link AssistenteTecnica}. Lidos na subida em produção;
 * os testes trocam o valor por um bean.
 */
public interface ConfigDaAssistente {

	String chaveDaApi();

	String modeloPedido();
}
