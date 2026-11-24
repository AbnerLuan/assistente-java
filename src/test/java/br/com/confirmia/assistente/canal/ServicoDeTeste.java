package br.com.confirmia.assistente.canal;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import br.com.confirmia.assistente.base.whatsapp.ContextoDaMensagem;
import br.com.confirmia.assistente.webhook.EncaminhamentoAoServico;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/** O EncaminhamentoAoServico de teste (@Primary, D11): só grava o que recebeu. */
public class ServicoDeTeste implements EncaminhamentoAoServico {

	public record Chamada(ContextoDaMensagem contexto, Entrada entrada) {
	}

	private final List<Chamada> chamadas = new CopyOnWriteArrayList<>();

	@Override
	public void encaminhar(ContextoDaMensagem contexto, Entrada entrada) {
		chamadas.add(new Chamada(contexto, entrada));
	}

	public List<Chamada> chamadas() {
		return List.copyOf(chamadas);
	}

	public void zerar() {
		chamadas.clear();
	}
}
