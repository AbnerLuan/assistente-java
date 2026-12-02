package br.com.confirmia.assistente.agenda.infra;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O laço do pendente vencido (DA12): a cada 60 s, em cada cliente ativo com o portão aberto, vence os pendentes com {@code pendente_ate} no passado. Só sobe com a chave geral da agenda e com as
 * tarefas de fundo do atendimento ligadas ({@code assistente.atendimento.tarefas-de-fundo}, que os testes desligam: eles chamam {@link #voltarEmCadaCliente} direto). A thread nunca morre por
 * exceção (loga e segue); o desligamento a interrompe e espera até 5 s.
 */
@Component
@NoPerfilAtendimento
public class LacoDaExpiracao implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDaExpiracao.class);
	static final Duration INTERVALO = Duration.ofSeconds(60);

	private final PercursoDosClientes percurso;
	private final PortaoDaAgenda portao;
	private final OperacoesDaAgenda operacoes;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	LacoDaExpiracao(PercursoDosClientes percurso, PortaoDaAgenda portao, OperacoesDaAgenda operacoes,
			@Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean tarefasDeFundo) {
		this.percurso = percurso;
		this.portao = portao;
		this.operacoes = operacoes;
		this.tarefasDeFundo = tarefasDeFundo;
	}

	/** Uma volta: vence os pendentes de cada cliente ativo com a agenda ligada; devolve quantos venceram. */
	public int voltarEmCadaCliente() {
		var vencidos = new java.util.concurrent.atomic.AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: pendente vencido", cliente -> {
			if (portao.valeParaCliente()) {
				vencidos.addAndGet(operacoes.expirarVencidos());
			}
		});
		return vencidos.get();
	}

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !portao.chaveLigada() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-da-expiracao").start(ContextoDoCliente.propagar(this::rodar));
	}

	private void rodar() {
		while (rodando) {
			try {
				voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Agenda: falha no laço do pendente vencido", PercursoDosClientes.semMensagem(erro));
			}
			try {
				Thread.sleep(INTERVALO);
			}
			catch (InterruptedException interrompido) {
				return;
			}
		}
	}

	@Override
	public synchronized void stop() {
		rodando = false;
		Thread t = laco;
		laco = null;
		if (t != null) {
			t.interrupt();
			try {
				t.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 1000;
	}
}
