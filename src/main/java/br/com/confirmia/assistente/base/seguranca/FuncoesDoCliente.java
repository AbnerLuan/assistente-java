package br.com.confirmia.assistente.base.seguranca;

import java.util.Set;

/**
 * As funções técnicas (spec P, D5): para usuário de cliente que não é o da instalação nunca valem, mesmo gravadas no banco. As telas técnicas ficam só para a
 * equipe; o painel esconder o botão não é trava, a trava é esta, no servidor e sem chave. O que o cliente usa: {@code numeros}, {@code atendimento_indicadores},
 * {@code atendimento_conversas}, {@code atendimento_envio}, {@code atendimento_fila}, {@code atendimento_bloqueios} e {@code atendimento_exclusao}.
 * A barreira vale para o usuário do cliente; a equipe operando o cliente por uma sessão de acesso (F4) é o dono da sessão e passa antes de chegar aqui (spec O, D7).
 */
public final class FuncoesDoCliente {

	/** As funções que só a operação alcança: o modelo da IA, os comandos e o provedor (config), a sombra, o envio em massa, a integração, a assistente técnica e os logs. */
	public static final Set<String> TECNICAS = Set.of("conversas", "atendimento_config", "atendimento_sombra", "atendimento_envio_massa",
			"atendimento_integracao", "atendimento_assistente", CatalogoDePermissoes.FUNCAO_LOGS);

	private FuncoesDoCliente() {
	}

	public static boolean tecnica(String funcao) {
		return TECNICAS.contains(funcao);
	}
}
