package br.com.confirmia.assistente.canal;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;

import br.com.confirmia.assistente.agentes.CerebroDoAgente;
import br.com.confirmia.assistente.base.whatsapp.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/**
 * O CerebroDoAgente de teste (@Primary, D11): grava o que recebeu e pode segurar (dentro do lock da conversa), lançar ou
 * responder pelo canal do contexto, como o cérebro da spec 10 responderia. Thread-safe; zerado a cada teste.
 */
public class CerebroDeTeste implements CerebroDoAgente {

	public record Chamada(ContextoDaMensagem contexto, Entrada entrada, byte[] imagem) {
	}

	public static final class Retencao {

		private final CountDownLatch entrou = new CountDownLatch(1);
		private final CountDownLatch liberar = new CountDownLatch(1);

		public boolean aguardarEntrada() {
			try {
				return entrou.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				return false;
			}
		}

		public void liberar() {
			liberar.countDown();
		}
	}

	private final List<Chamada> chamadas = new CopyOnWriteArrayList<>();
	private final List<Retencao> retencoes = new CopyOnWriteArrayList<>();
	private volatile Consumer<Chamada> acao = c -> {
	};

	@Override
	public void continuar(ContextoDaMensagem contexto, Entrada entrada, byte[] imagem) {
		var chamada = new Chamada(contexto, entrada, imagem);
		chamadas.add(chamada);
		acao.accept(chamada);
	}

	public List<Chamada> chamadas() {
		return List.copyOf(chamadas);
	}

	/** Os textos que o cérebro recebeu, na ordem em que as chamadas começaram. */
	public List<String> textos() {
		return chamadas.stream().map(c -> c.entrada().texto()).toList();
	}

	public void zerar() {
		liberarTudo();
		chamadas.clear();
		retencoes.clear();
		acao = c -> {
		};
	}

	public void liberarTudo() {
		retencoes.forEach(Retencao::liberar);
	}

	public void aoReceber(Consumer<Chamada> nova) {
		acao = nova;
	}

	public void lancar(RuntimeException erro) {
		acao = c -> {
			throw erro;
		};
	}

	/** Responde pelo canal do contexto (o CanalDaMensagem: confere a origem e pega a trava de envio). */
	public void responder(String texto) {
		acao = c -> c.contexto().canal().enviarTexto(c.entrada().jid(), texto, c.contexto().conversa().id());
	}

	/** Segura (dentro do lock da conversa) toda chamada que casa com o alvo, até liberar; depois executa a ação anterior. */
	public Retencao segurar(Predicate<Chamada> alvo) {
		var r = new Retencao();
		retencoes.add(r);
		var anterior = acao;
		acao = c -> {
			if (alvo.test(c)) {
				r.entrou.countDown();
				try {
					if (!r.liberar.await(40, TimeUnit.SECONDS)) {
						throw new IllegalStateException("retenção nunca liberada (teste travado)");
					}
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			}
			anterior.accept(c);
		};
		return r;
	}
}
