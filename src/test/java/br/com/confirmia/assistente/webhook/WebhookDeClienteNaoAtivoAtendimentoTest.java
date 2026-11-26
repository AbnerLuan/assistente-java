package br.com.confirmia.assistente.webhook;

import org.springframework.test.context.TestPropertySource;

/** CAF4.22 no ATENDIMENTO. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class WebhookDeClienteNaoAtivoAtendimentoTest extends WebhookDeClienteNaoAtivoBase {
}
