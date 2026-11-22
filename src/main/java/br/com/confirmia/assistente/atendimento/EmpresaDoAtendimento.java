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

	/** O erro do encaixe padrão: o endpoint nem o gateway estão configurados (o padrão nunca é chamado, {@link #configurado()} é false). */
	final class NaoConfigurada extends IllegalStateException {

		NaoConfigurada() {
			super("endpoint da empresa não configurado");
		}
	}

	/**
	 * O endpoint ou o gateway da empresa (spec 12b D3). O padrão nunca é chamado: se for, lança {@link NaoConfigurada}, que o
	 * {@link ProvedorDoAtendimento} transforma em {@code erro = interno}, como o {@code except} do provedor.py:350-353.
	 */
	default ContratoDaResposta.Resultado chamar(java.util.Map<String, Object> pedido, long conversaId) {
		throw new NaoConfigurada();
	}

	/** "sincrono" (padrão) ou "gateway". */
	default String transporte() {
		return "sincrono";
	}

	/**
	 * O comando do colaborador (spec 27, 13b): só o gateway o atende. O padrão nunca é chamado, porque sem o gateway ligado o comando
	 * responde {@code indisponivel} antes.
	 */
	default ContratoDaResposta.Resultado chamarComando(java.util.Map<String, Object> envelope) {
		throw new NaoConfigurada();
	}
}
