package br.com.confirmia.assistente.atendimento.painel;

import br.com.confirmia.assistente.base.erro.ErroHttp;

/** O 422 de ligar a IA sem provedor configurado: sinal estável para quem quer reescrever a mensagem (a rota do cliente não fala em "nuvem" nem em "endpoint"). */
class ProvedorNaoConfigurado extends ErroHttp {

	ProvedorNaoConfigurado(String detalhe) {
		super(422, detalhe);
	}
}
