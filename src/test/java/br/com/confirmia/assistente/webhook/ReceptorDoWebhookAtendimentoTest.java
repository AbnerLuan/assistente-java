package br.com.confirmia.assistente.webhook;

import org.springframework.test.context.TestPropertySource;

/** CA03.1 a CA03.3 no ATENDIMENTO (instâncias atend-*, destino é o ProcessadorDoAtendimento). */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ReceptorDoWebhookAtendimentoTest extends ReceptorDoWebhookBase {
}
