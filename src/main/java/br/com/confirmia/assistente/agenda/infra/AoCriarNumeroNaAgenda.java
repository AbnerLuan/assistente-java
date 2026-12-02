package br.com.confirmia.assistente.agenda.infra;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ConfiguracaoDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.NumeroCriado;

/**
 * Trata o {@link NumeroCriado}: com o portão aberto para o cliente, o número novo é apontado para a agenda quando o cliente tem exatamente uma ({@code garantirPadrao} faz isso e é idempotente).
 * Com o portão fechado nada da agenda é lido. A falha não derruba a criação do número.
 */
@Component
@NoPerfilAtendimento
class AoCriarNumeroNaAgenda {

	private static final Logger log = LoggerFactory.getLogger(AoCriarNumeroNaAgenda.class);

	private final PortaoDaAgenda portao;
	private final ConfiguracaoDaAgenda configuracao;

	AoCriarNumeroNaAgenda(PortaoDaAgenda portao, ConfiguracaoDaAgenda configuracao) {
		this.portao = portao;
		this.configuracao = configuracao;
	}

	@EventListener
	void aoCriar(NumeroCriado evento) {
		if (!portao.valeParaCliente()) {
			return;
		}
		try {
			configuracao.garantirPadrao();
		}
		catch (RuntimeException erro) {
			log.error("Agenda: não foi possível apontar o número {} para a agenda", evento.numeroId(), PercursoDosClientes.semMensagem(erro));
		}
	}
}
