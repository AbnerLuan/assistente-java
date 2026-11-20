package br.com.confirmia.assistente.atendimento;

/**
 * O encaixe da spec 13 (D4) nos testes da 12a: liga e desliga o "provedor configurado" sem ler ATENDIMENTO_LLM_URL. Nenhum
 * cliente HTTP: a 12a nem tem cliente para a empresa.
 */
public class EmpresaDeTeste implements EmpresaDoAtendimento {

	public volatile boolean configurado = true;
	public volatile boolean gateway = false;

	@Override
	public boolean configurado() {
		return configurado;
	}

	@Override
	public boolean gatewayAtivo() {
		return gateway;
	}
}
