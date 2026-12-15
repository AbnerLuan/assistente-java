package br.com.confirmia.assistente.base.email;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;

/** Para os testes que sobem um contexto com outros dados da empresa (spec CN, CN2): devolve ao molde dos e-mails o padrão, que é o de todo outro contexto. */
public final class Molde {

	private Molde() {
	}

	public static void voltarAoPadrao() {
		ModelosDeEmail.usar(DadosDaEmpresa.PADRAO);
	}
}
