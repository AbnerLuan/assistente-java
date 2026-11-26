package br.com.confirmia.assistente.webhook;

import org.springframework.test.context.TestPropertySource;

/** QA da F3c no ATENDIMENTO: o ciclo do reprocesso chamado direto. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class ReprocessoDoWebhookAtendimentoTest extends ReprocessoDoWebhookBase {
}
