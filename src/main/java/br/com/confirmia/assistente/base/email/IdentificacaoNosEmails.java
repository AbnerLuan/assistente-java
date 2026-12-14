package br.com.confirmia.assistente.base.email;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;

/** Entrega ao molde dos e-mails, que é estático, os dados da empresa da configuração (spec CN, CN2). Sem este bean (teste sem Spring), vale {@link DadosDaEmpresa#PADRAO}. */
@Component
class IdentificacaoNosEmails {

	IdentificacaoNosEmails(DadosDaEmpresa dados) {
		ModelosDeEmail.usar(dados);
	}
}
