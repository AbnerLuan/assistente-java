package br.com.confirmia.assistente.contrato;

import org.springframework.test.context.TestPropertySource;

/** CA20.3 no perfil ATENDIMENTO. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.suporte.ativo=true"})
class ContratoDasRotasAtendimentoTest extends ContratoDasRotasBase {

	@Override
	String perfil() {
		return "atendimento";
	}
}
