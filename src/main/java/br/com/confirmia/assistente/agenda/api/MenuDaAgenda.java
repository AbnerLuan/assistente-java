package br.com.confirmia.assistente.agenda.api;

import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ItemDoMenuDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O item {@code agenda-configurar} do menu do painel do cliente (spec AG2, DAG2.17): com o portão aberto (chave geral e função extra) e só a quem edita {@code cliente_config}. */
@Component
@NoPerfilAtendimento
class MenuDaAgenda implements ItemDoMenuDoCliente {

	static final String ITEM = "agenda-configurar";

	private final PortaoDaAgenda portao;

	MenuDaAgenda(PortaoDaAgenda portao) {
		this.portao = portao;
	}

	@Override
	public Optional<String> item(Map<String, String> funcoes) {
		return portao.valeParaCliente() && "editar".equals(funcoes.get("cliente_config")) ? Optional.of(ITEM) : Optional.empty();
	}
}
