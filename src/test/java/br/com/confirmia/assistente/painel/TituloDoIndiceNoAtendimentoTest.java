package br.com.confirmia.assistente.painel;

import org.springframework.test.context.TestPropertySource;

/** CAZ.9 no ATENDIMENTO: a aba abre como "Deu Retorno". */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class TituloDoIndiceNoAtendimentoTest extends BaseDoTituloDoIndice {

	@Override
	String tituloEsperado() {
		return "Deu Retorno";
	}
}
