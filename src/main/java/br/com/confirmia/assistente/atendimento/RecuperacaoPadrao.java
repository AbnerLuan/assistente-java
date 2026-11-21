package br.com.confirmia.assistente.atendimento;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/** O padrão da D3: sem comandos de colaborador para recuperar. A spec 13 o troca por uma implementação {@code @Primary}. */
@Component
@NoPerfilAtendimento
public class RecuperacaoPadrao implements RecuperacaoDosComandos {

	@Override
	public void recuperar() {
	}
}
