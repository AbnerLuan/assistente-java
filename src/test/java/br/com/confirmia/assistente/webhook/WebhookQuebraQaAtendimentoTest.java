package br.com.confirmia.assistente.webhook;

import org.springframework.test.context.TestPropertySource;

/** QA da F2b no ATENDIMENTO. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class WebhookQuebraQaAtendimentoTest extends WebhookQuebraQaBase {
}
