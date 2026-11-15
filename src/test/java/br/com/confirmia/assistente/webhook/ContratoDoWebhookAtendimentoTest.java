package br.com.confirmia.assistente.webhook;

import org.springframework.test.context.TestPropertySource;

/** CA03.14 no ATENDIMENTO. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ContratoDoWebhookAtendimentoTest extends ContratoDoWebhookBase {
}
