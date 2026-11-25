package br.com.confirmia.assistente.isolamento;

import org.springframework.test.context.TestPropertySource;

/** CAF2.16 no ATENDIMENTO (instâncias atend-*, o destino é o processador do atendimento). */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class WebhookEntreClientesAtendimentoTest extends WebhookEntreClientesBase {
}
