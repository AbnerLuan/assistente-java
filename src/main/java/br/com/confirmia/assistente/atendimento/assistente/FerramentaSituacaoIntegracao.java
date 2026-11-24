package br.com.confirmia.assistente.atendimento.assistente;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.atendimento.IntegracaoDoPainel;

/** {@code situacao_integracao}: a situação da integração com o endpoint ou gateway da empresa, a mesma da tela Integração técnica. */
final class FerramentaSituacaoIntegracao implements FerramentaDaAssistente {

	private final Map<String, Object> propriedades = new LinkedHashMap<>();
	private final IntegracaoDoPainel integracao;

	FerramentaSituacaoIntegracao(IntegracaoDoPainel integracao) {
		this.integracao = integracao;
	}

	@Override
	public String nome() {
		return "situacao_integracao";
	}

	@Override
	public String descricao() {
		return "A situação da integração com o endpoint ou gateway da empresa (a mesma da tela "
				+ "Integração técnica), com os últimos erros. Sem segredos.";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of();
	}

	@Override
	public Object executar(Map<String, Object> args) {
		return integracao.situacao();
	}
}
