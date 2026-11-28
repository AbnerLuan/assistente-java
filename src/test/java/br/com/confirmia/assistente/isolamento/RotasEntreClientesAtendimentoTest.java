package br.com.confirmia.assistente.isolamento;

import org.springframework.test.context.TestPropertySource;

/** CAF2.15 no ATENDIMENTO (o contrato {@code docs/contrato/openapi-atendimento.json}, com as rotas {@code /api/atendimento/**}). */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.suporte.ativo=true"})
class RotasEntreClientesAtendimentoTest extends RotasEntreClientesBase {

	RotasEntreClientesAtendimentoTest() {
		super("atendimento");
	}

	@Override
	int minimoDeListasComDado() {
		return 8;
	}
}
