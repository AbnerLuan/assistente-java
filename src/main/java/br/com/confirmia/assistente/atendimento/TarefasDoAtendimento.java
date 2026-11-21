package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/**
 * Os laços de fundo do ATENDIMENTO (spec 12a, D11): os realertas (a cada 60 s, transferencia.rodar_realertas) e a retenção (todo dia às
 * 04:00 do Clock, retencao.rodar), mais o gancho da subida ({@link ModuloAtendimento#aoSubir}). Ligados por
 * {@code assistente.atendimento.tarefas-de-fundo} (padrão true; false nos testes, que chamam {@link Realertas#realertar} e
 * {@link Retencao#expurgar} direto, como a fixture do Python troca os laços). No Python os realertas são filho do agendador e começam
 * depois da recuperação (agendador.py:850): a 12b move a subida deles para lá, sem mudar o comportamento.
 *
 * <p>
 * Cada laço é uma thread virtual que nunca morre por exceção (loga e segue). O desligamento (mesma fase dos outros laços do
 * processo, {@code stop(Runnable)}) interrompe os dois e espera até 5 s por eles.
 */
@Component
@NoPerfilAtendimento
public class TarefasDoAtendimento implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(TarefasDoAtendimento.class);

	private final Realertas realertas;
	private final Retencao retencao;
	private final ModuloAtendimento modulo;
	private final Clock relogio;
	private final boolean ligadas;
	private volatile boolean rodando;
	private volatile Thread lacoDeRealertas;
	private volatile Thread lacoDaRetencao;

	TarefasDoAtendimento(Realertas realertas, Retencao retencao, ModuloAtendimento modulo, Clock relogio,
			@Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean ligadas) {
		this.realertas = realertas;
		this.retencao = retencao;
		this.modulo = modulo;
		this.relogio = relogio;
		this.ligadas = ligadas;
	}

	@Override
	public synchronized void start() {
		if (!ligadas || rodando) {
			return;
		}
		// modulos.ao_subir() do lifespan: uma linha de configuração para cada número. Falha só vira log (o schema é do Python)
		try {
			modulo.aoSubir();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao garantir a configuração dos números na subida", erro);
		}
		rodando = true;
		lacoDeRealertas = Thread.ofVirtual().name("laco-de-realertas").start(this::rodarRealertas);
		lacoDaRetencao = Thread.ofVirtual().name("laco-da-retencao").start(this::rodarRetencao);
	}

	/** O laço (a cada 60 s). Nunca morre por exceção: loga e segue. */
	private void rodarRealertas() {
		while (rodando) {
			try {
				realertas.realertar();
			}
			catch (Exception erro) {
				log.error("Atendimento: falha no laço de realertas", erro);
			}
			if (!dormir(Duration.ofSeconds(Realertas.INTERVALO_S))) {
				return;
			}
		}
	}

	/** Dorme até as 04:00 antes do primeiro expurgo: nos testes, que nunca esperam até lá, ele não faz nada. */
	private void rodarRetencao() {
		while (rodando) {
			double segundos = retencao.segundosAteOExpurgo(LocalDateTime.now(relogio));
			if (!dormir(Duration.ofNanos((long) (segundos * 1e9)))) {
				return;
			}
			try {
				Map<String, Long> apagados = retencao.expurgar(LocalDateTime.now(relogio));
				log.info("Retenção do atendimento: {} mensagem(ns), {} pedido(s) e {} comando(s) apagados", apagados.get("mensagens"),
						apagados.get("pedidos"), apagados.getOrDefault("comandos", 0L));
			}
			catch (Exception erro) {
				log.error("Atendimento: falha no expurgo da retenção", erro);
			}
			// Sem isto, um expurgo que terminasse ainda às 04:00:00 calcularia espera zero
			if (!dormir(Duration.ofSeconds(1))) {
				return;
			}
		}
	}

	/** False se o desligamento interrompeu a espera. */
	private boolean dormir(Duration tempo) {
		try {
			Thread.sleep(tempo);
			return rodando;
		}
		catch (InterruptedException interrompido) {
			return false;
		}
	}

	@Override
	public void stop(Runnable callback) {
		rodando = false;
		interromper();
		Thread.ofPlatform().name("desligamento-do-atendimento").start(() -> {
			try {
				stop();
			}
			finally {
				callback.run();
			}
		});
	}

	@Override
	public synchronized void stop() {
		rodando = false;
		interromper();
		esperar(lacoDeRealertas);
		esperar(lacoDaRetencao);
		lacoDeRealertas = null;
		lacoDaRetencao = null;
	}

	private void interromper() {
		for (Thread laco : new Thread[] { lacoDeRealertas, lacoDaRetencao }) {
			if (laco != null) {
				laco.interrupt();
			}
		}
	}

	private static void esperar(Thread laco) {
		if (laco == null) {
			return;
		}
		try {
			laco.join(Duration.ofSeconds(5));
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		// A mesma dos outros laços do processo: sobe por último e, no desligamento, para primeiro
		return Integer.MAX_VALUE - 1000;
	}
}
