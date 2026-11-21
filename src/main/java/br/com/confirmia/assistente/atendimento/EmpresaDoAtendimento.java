package br.com.confirmia.assistente.atendimento;

/**
 * O encaixe da spec 13 (D4): o endpoint e o gateway da empresa. A 12a não lê ATENDIMENTO_LLM_URL, ATENDIMENTO_LLM_AUTH_* nem
 * ATENDIMENTO_LLM_MODO: quem lê é a 13, que troca o padrão ({@link EmpresaNaoConfigurada}) pela implementação real.
 */
public interface EmpresaDoAtendimento {

	/** O {@code endpoint.configurado()}: a empresa tem o endpoint configurado? Padrão: não. */
	default boolean configurado() {
		return false;
	}

	/** O {@code gateway.ativo()}: ATENDIMENTO_LLM_MODO=gateway? Padrão: não. */
	default boolean gatewayAtivo() {
		return false;
	}
}
