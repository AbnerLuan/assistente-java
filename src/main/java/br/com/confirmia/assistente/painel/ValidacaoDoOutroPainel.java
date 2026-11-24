package br.com.confirmia.assistente.painel;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Segredos;

/**
 * O lifespan do Python chama {@code validar_outro_painel} antes de qualquer escrita: aqui a configuração inválida derruba o
 * contexto na criação deste bean (D10 da spec 09). As duas vazias deixam o recurso desligado.
 */
@Component
class ValidacaoDoOutroPainel {

	ValidacaoDoOutroPainel(Segredos segredos) {
		OutroPainel.validar(segredos.painelMasterSecret(), segredos.painelOutroUrl(), segredos.jwtSecret());
	}
}
