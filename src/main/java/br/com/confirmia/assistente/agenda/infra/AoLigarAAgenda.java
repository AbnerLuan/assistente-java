package br.com.confirmia.assistente.agenda.infra;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ConfiguracaoDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.FuncaoDoClienteMudou;

/**
 * Trata o {@link FuncaoDoClienteMudou} (DA4): com a chave geral ligada e a função {@code agenda} ligada para o cliente, cria a agenda padrão dele. Desligar não apaga nada. Uma falha vira log
 * de erro sem dado pessoal e não desfaz a linha do histórico: {@code garantirPadrao} é idempotente e a AG2 o chama de novo ao abrir a configuração.
 *
 * <p>O evento chega na thread do pedido da equipe, que já tem um cliente no contexto (o da instalação do membro): o contexto não troca de cliente. Por isso o trabalho roda numa thread virtual
 * nova, sem contexto, que entra no cliente certo; quem publicou espera o fim.
 */
@Component
@NoPerfilAtendimento
class AoLigarAAgenda {

	private static final Logger log = LoggerFactory.getLogger(AoLigarAAgenda.class);

	private final PortaoDaAgenda portao;
	private final ConfiguracaoDaAgenda configuracao;

	AoLigarAAgenda(PortaoDaAgenda portao, ConfiguracaoDaAgenda configuracao) {
		this.portao = portao;
		this.configuracao = configuracao;
	}

	@EventListener
	void aoMudar(FuncaoDoClienteMudou evento) {
		if (!portao.chaveLigada() || !PortaoDaAgenda.FUNCAO.equals(evento.funcao()) || !evento.ligada()) {
			return;
		}
		Thread trabalho = Thread.ofVirtual().name("agenda-padrao").unstarted(() -> {
			try {
				ContextoDoCliente.executar(new IdDoCliente(evento.clienteId()), () -> configuracao.garantirPadrao());
			}
			catch (RuntimeException erro) {
				log.error("Agenda: não foi possível criar a agenda padrão do cliente {}", evento.clienteId(), PercursoDosClientes.semMensagem(erro));
			}
		});
		trabalho.start();
		try {
			trabalho.join();
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
	}
}
