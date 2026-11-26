package br.com.confirmia.assistente.webhook;

import org.springframework.test.context.TestPropertySource;

/** QA da F3c no ATENDIMENTO (instâncias atend-*, o destino é o processador do atendimento). */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class WebhookPeloMenosUmaVezAtendimentoTest extends WebhookPeloMenosUmaVezBase {
}
