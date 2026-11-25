package br.com.confirmia.assistente.isolamento;

/** CAF2.15 no PESSOAL (o contrato {@code docs/contrato/openapi-pessoal.json}). */
class RotasEntreClientesPessoalTest extends RotasEntreClientesBase {

	RotasEntreClientesPessoalTest() {
		super("pessoal");
	}

	@Override
	int minimoDeListasComDado() {
		return 5;
	}
}
