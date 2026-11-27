package br.com.confirmia.assistente.base.cliente;

import org.springframework.test.context.TestPropertySource;

/** D15 no ATENDIMENTO. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class ClientePendenteAtendimentoTest extends ClientePendenteBase {
}
