package br.com.confirmia.assistente.equipe;

import org.springframework.test.context.TestPropertySource;

/** As rotas da equipe no ATENDIMENTO (o código é o mesmo nos dois perfis). */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class EquipeControllerAtendimentoTest extends EquipeControllerBase {
}
