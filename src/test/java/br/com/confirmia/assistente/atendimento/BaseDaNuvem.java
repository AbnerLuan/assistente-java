package br.com.confirmia.assistente.atendimento;

import org.springframework.test.context.TestPropertySource;

/**
 * {@link BaseDoAgendador} com o provedor NUVEM (ATENDIMENTO_PROVEDOR=nuvem, chave sintética da falsa): a IA na nuvem fala com a
 * AnthropicFalsa do loopback pelo segundo cliente (D4). Tempos curtos de teste: 1 s por etapa e 5 s de prazo total (o padrão de
 * produção é 300 s e 300 s; a constante RECUPERAR_ABERTO_ATE_MIN continua 15 min).
 */
@TestPropertySource(properties = { "assistente.atendimento.provedor=nuvem", "assistente.atendimento.nuvem.timeout=1s",
		"assistente.atendimento.prazo-total=5s" })
public abstract class BaseDaNuvem extends BaseDoAgendador {

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}
}
