package br.com.confirmia.assistente.numeros;

import org.springframework.test.context.TestPropertySource;

/** CA02.1 no perfil ATENDIMENTO: a função {@code numeros} vale nos dois perfis. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class PermissaoDeNumerosAtendimentoTest extends PermissaoDeNumerosBase {
}
