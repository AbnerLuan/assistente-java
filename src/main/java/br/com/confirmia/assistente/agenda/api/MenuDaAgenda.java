package br.com.confirmia.assistente.agenda.api;

import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ItemDoMenuDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O item da agenda no menu do painel do cliente, só com o portão aberto (chave geral e função extra): {@code agenda} (o calendário, spec AG3, DAG3.2) para quem tem a função {@code agenda} em qualquer
 * nível; {@code agenda-configurar} (spec AG2, DAG2.17) para quem não a tem mas edita {@code cliente_config}.
 */
@Component
@NoPerfilAtendimento
class MenuDaAgenda implements ItemDoMenuDoCliente {

	static final String CALENDARIO = "agenda";
	static final String CONFIGURAR = "agenda-configurar";

	private final PortaoDaAgenda portao;

	MenuDaAgenda(PortaoDaAgenda portao) {
		this.portao = portao;
	}

	@Override
	public Optional<String> item(Map<String, String> funcoes) {
		if (!portao.valeParaCliente()) {
			return Optional.empty();
		}
		if (funcoes.containsKey(PortaoDaAgenda.FUNCAO)) {
			return Optional.of(CALENDARIO);
		}
		return "editar".equals(funcoes.get("cliente_config")) ? Optional.of(CONFIGURAR) : Optional.empty();
	}
}
