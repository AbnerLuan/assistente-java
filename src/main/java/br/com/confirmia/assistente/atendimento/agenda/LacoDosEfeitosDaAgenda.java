package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O varredor dos efeitos da agenda (AG4, DG4.7): a cada 60 s, em cada cliente ativo com o portão aberto, aplica de novo os eventos das últimas 24 h sem a marca de efeitos (queda entre o
 * commit e o ouvinte, mensagem adiada pela janela de 08:00 às 20:00). Só sobe com a chave geral da agenda e as tarefas de fundo do atendimento ligadas (os testes as desligam e chamam
 * {@link #voltarEmCadaCliente}). A thread nunca morre por exceção; o desligamento a interrompe e espera até 5 s.
 */
@Component
@EnableConfigurationProperties(PropriedadesDasTarefasDoAtendimento.class)
@NoPerfilAtendimento
public class LacoDosEfeitosDaAgenda implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDosEfeitosDaAgenda.class);
	static final Duration INTERVALO = Duration.ofSeconds(60);

	private final PercursoDosClientes percurso;
	private final PortaoDaAgenda portao;
	private final EfeitosDaAgenda efeitos;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	LacoDosEfeitosDaAgenda(PercursoDosClientes percurso, PortaoDaAgenda portao, EfeitosDaAgenda efeitos,
			PropriedadesDasTarefasDoAtendimento tarefas) {
		this.percurso = percurso;
		this.portao = portao;
		this.efeitos = efeitos;
		this.tarefasDeFundo = tarefas.tarefasDeFundo();
	}

	/** Uma volta: os efeitos pendentes de cada cliente ativo com a agenda ligada; devolve quantos eventos completou. */
	public int voltarEmCadaCliente() {
		var completos = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: efeitos dos eventos", cliente -> {
			if (portao.valeParaCliente()) {
				completos.addAndGet(efeitos.varrer());
			}
		});
		return completos.get();
	}

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !portao.chaveLigada() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-dos-efeitos-da-agenda").start(ContextoDoCliente.propagar(this::rodar));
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
				log.error("Agenda: falha no laço dos efeitos", PercursoDosClientes.semMensagem(erro));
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
