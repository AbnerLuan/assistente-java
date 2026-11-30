package br.com.confirmia.assistente.atendimento.memoria;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O laço de fundo da memória do contato (spec M, D4): a cada 60 s chama a extração em cada cliente ativo. Só sobe com {@code assistente.memoria-do-contato.ativo} ligada e com
 * as tarefas de fundo do atendimento ligadas ({@code assistente.atendimento.tarefas-de-fundo}, que os testes desligam: eles chamam {@link ExtratorDaMemoria#voltarEmCadaCliente}
 * direto). A thread nunca morre por exceção (loga e segue); o desligamento a interrompe e espera até 5 s.
 */
@Component
@NoPerfilAtendimento
public class LacoDaMemoria implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDaMemoria.class);
	static final Duration INTERVALO = Duration.ofSeconds(60);

	private final ExtratorDaMemoria extrator;
	private final MemoriaDoContato memoria;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @org.jspecify.annotations.Nullable Thread laco;

	LacoDaMemoria(ExtratorDaMemoria extrator, MemoriaDoContato memoria, @Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean tarefasDeFundo) {
		this.extrator = extrator;
		this.memoria = memoria;
		this.tarefasDeFundo = tarefasDeFundo;
	}

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !memoria.chaveAtiva() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-da-memoria").start(ContextoDoCliente.propagar(this::rodar));
	}

	private void rodar() {
		while (rodando) {
			try {
				extrator.voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha no laço da memória do contato", erro);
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
