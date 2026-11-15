package br.com.confirmia.assistente.sessao;

import org.springframework.test.context.TestPropertySource;

/** CA04.11 no perfil ATENDIMENTO (outro contexto). */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class CatalogoDePermissoesAtendimentoTest extends CatalogoDePermissoesBase {
}
