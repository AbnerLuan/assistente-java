package br.com.confirmia.assistente.atendimento;

import org.springframework.test.context.TestPropertySource;

/** CAG1.10 (b), cenário 1: a chave geral ligada e a função {@code agenda} desligada para o cliente. */
@TestPropertySource(properties = "assistente.agenda.ativo=true")
class AtendimentoSemAgendaTest extends BaseDoAtendimentoSemAgenda {
}
