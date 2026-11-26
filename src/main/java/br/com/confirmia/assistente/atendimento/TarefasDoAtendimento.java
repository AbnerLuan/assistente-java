package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CancellationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os laços de fundo do ATENDIMENTO (spec 12a, D11): a retenção (todo dia às 04:00 do Clock, retencao.rodar) e o gancho da subida
 * ({@link ModuloAtendimento#aoSubir}). Ligados por {@code assistente.atendimento.tarefas-de-fundo} (padrão true; false nos testes,
 * que chamam {@link Retencao#expurgar} direto, como a fixture do Python troca os laços). Os realertas (a cada 60 s) são filho do
 * agendador no Python e começam depois da recuperação (agendador.py:850): desde a 12b sobem no {@link Agendador}.
 *
 * <p>
 * O laço é uma thread virtual que nunca morre por exceção (loga e segue). O desligamento (mesma fase dos outros laços do
 * processo, {@code stop(Runnable)}) o interrompe e espera até 5 s por ele.
 */
@Component
@NoPerfilAtendimento
public class TarefasDoAtendimento implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(TarefasDoAtendimento.class);

	private final Retencao retencao;
	private final ModuloAtendimento modulo;
	private final Clock relogio;
	private final boolean ligadas;
	private final PercursoDosClientes percurso;
	private volatile boolean rodando;
	private volatile Thread lacoDaRetencao;

	TarefasDoAtendimento(Retencao retencao, ModuloAtendimento modulo, Clock relogio,
			@Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean ligadas, PercursoDosClientes percurso) {
		this.retencao = retencao;
		this.modulo = modulo;
		this.relogio = relogio;
		this.ligadas = ligadas;
		this.percurso = percurso;
	}

	@Override
	public synchronized void start() {
		if (!ligadas || rodando) {
			return;
		}
		// modulos.ao_subir() do lifespan: uma linha de configuração para cada número. Falha só vira log (o schema é do Python)
		try {
			aoSubirEmCadaCliente();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao garantir a configuração dos números na subida", erro);
		}
		rodando = true;
		lacoDaRetencao = Thread.ofVirtual().name("laco-da-retencao").start(this::rodarRetencao);
	}

	/** A configuração dos números na subida, em cada cliente ativo. */
	void aoSubirEmCadaCliente() {
		percurso.paraCada(Alcance.ATIVOS, "configuração dos números na subida", cliente -> modulo.aoSubir());
	}

	/** Retenção percorre todos os clientes, inclusive suspensos e encerrados: o prazo de guarda vale para quem saiu (F3, D3). */
	void expurgarEmCadaCliente(LocalDateTime momento) {
		percurso.paraCada(Alcance.TODOS, "retenção do atendimento", cliente -> {
			Map<String, Long> apagados = retencao.expurgar(momento);
			log.info("Retenção do atendimento (cliente {}): {} mensagem(ns), {} pedido(s) e {} comando(s) apagados", cliente, apagados.get("mensagens"),
					apagados.get("pedidos"), apagados.getOrDefault("comandos", 0L));
		});
	}

	/** Dorme até as 04:00 antes do primeiro expurgo: nos testes, que nunca esperam até lá, ele não faz nada. */
	private void rodarRetencao() {
		while (rodando) {
			double segundos = retencao.segundosAteOExpurgo(LocalDateTime.now(relogio));
			if (!dormir(Duration.ofNanos((long) (segundos * 1e9)))) {
				return;
			}
			try {
				expurgarEmCadaCliente(LocalDateTime.now(relogio));
			}
			catch (CancellationException parando) {
				return;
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
		esperar(lacoDaRetencao);
		lacoDaRetencao = null;
	}

	private void interromper() {
		for (Thread laco : new Thread[]{lacoDaRetencao}) {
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
