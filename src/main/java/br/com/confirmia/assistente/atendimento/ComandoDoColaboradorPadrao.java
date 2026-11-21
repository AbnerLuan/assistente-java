package br.com.confirmia.assistente.atendimento;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.webhook.MensagemRecebida;

/** O padrão da D5: só o DEBUG; nada no banco. Em produção nunca roda (o papel 'comandos' só se configura pela rota da 14). */
@Component
@NoPerfilAtendimento
public class ComandoDoColaboradorPadrao implements ComandoDoColaborador {

	private static final Logger log = LoggerFactory.getLogger(ComandoDoColaboradorPadrao.class);

	@Override
	public void tratar(MensagemRecebida mensagem, String tipo) {
		log.debug("Mensagem {} ao número de comandos (instância {}): tratada na spec 13", mensagem.waMsgId(), mensagem.instancia());
	}
}
