package br.com.confirmia.assistente.central;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * O laço e o desligamento das rotinas da Central (central.py:1292-1326 e :1479-1491, main.py:126-134 e :159-173), só no PESSOAL
 * com CENTRAL_URL, CENTRAL_TOKEN e CENTRAL_NUMERO na subida. Numa thread virtual espera o intervalo ANTES de cada volta (inclusive da
 * primeira) e roda a volta numa thread própria: cancelar o laço no desligamento não corta um envio no meio. Uma volta por vez.
 *
 * <p>
 * Desligamento (mesma fase do {@code DisparoDeLembretes}): para de agendar e liga {@code parar}; espera a volta em curso até o prazo
 * (20 s); passado o prazo, interrompe a volta e grava o WARNING. A reserva interrompida fica e não sai de novo na próxima subida.
 */
@Component
@Conditional({SoNoPerfil.Pessoal.class, RotinaDaCentral.Configurada.class})
public class RotinaDaCentral implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(RotinaDaCentral.class);

	/** As três variáveis, na subida: a variável de ambiente crua quando existe, senão a propriedade; só espaço vale como vazio. */
	static final class Configurada implements Condition {

		@Override
		public boolean matches(ConditionContext contexto, AnnotatedTypeMetadata metadados) {
			return preenchida(contexto, "CENTRAL_URL", "assistente.central.url") && preenchida(contexto, "CENTRAL_TOKEN",
					"assistente.central-token") && preenchida(contexto, "CENTRAL_NUMERO", "assistente.central.numero");
		}

		private static boolean preenchida(ConditionContext contexto, String variavel, String propriedade) {
			String valor = null;
			if (contexto.getEnvironment() instanceof ConfigurableEnvironment configuravel) {
				Object crua = configuravel.getSystemEnvironment().get(variavel);
				if (crua != null) {
					valor = crua.toString();
				}
			}
			if (valor == null) {
				try {
					valor = contexto.getEnvironment().getProperty(propriedade);
				}
				catch (IllegalArgumentException semResolucao) {
					valor = null;
				}
			}
			return valor != null && !PythonTexto.strip(valor).isEmpty();
		}
	}

	private final LembretesDaCentral lembretes;
	private final RevisoesDaCentral revisoes;
	private final boolean ligadas;
	private final Duration intervalo;
	private final Duration prazoNoDesligamento;
	private final ClienteDaInstalacao instalacao;
	private volatile boolean rodando;
	private volatile AtomicBoolean parar = new AtomicBoolean();
	private volatile Thread laco;
	private volatile Thread voltaEmCurso;

	RotinaDaCentral(LembretesDaCentral lembretes, RevisoesDaCentral revisoes,
			@Value("${assistente.central.tarefas-de-fundo:true}") boolean ligadas,
			@Value("${assistente.central.intervalo-das-voltas:60s}") Duration intervalo,
			@Value("${assistente.central.prazo-no-desligamento:20s}") Duration prazoNoDesligamento, ClienteDaInstalacao instalacao) {
		this.lembretes = lembretes;
		this.revisoes = revisoes;
		this.ligadas = ligadas;
		this.intervalo = intervalo;
		this.prazoNoDesligamento = prazoNoDesligamento;
		this.instalacao = instalacao;
	}

	/** Uma volta: os lembretes e, se for a hora, as revisões. Um lado com erro não impede o outro. */
	public void volta(AtomicBoolean parar) {
		try {
			lembretes.verificarUmaVez(parar);
		}
		catch (CancellationException interrompida) {
			throw interrompida;
		}
		catch (Exception erro) {
			log.error("Falha ao verificar os lembretes da Central", erro);
		}
		if (parar != null && parar.get()) {
			return;
		}
		try {
			revisoes.verificarUmaVez(parar);
		}
		catch (CancellationException interrompida) {
			throw interrompida;
		}
		catch (Exception erro) {
			log.error("Falha ao verificar as revisões da Central", erro);
		}
	}

	// --- laço e desligamento ---

	@Override
	public synchronized void start() {
		if (!ligadas || rodando) {
			return;
		}
		rodando = true;
		var sinal = new AtomicBoolean();
		parar = sinal;
		laco = Thread.ofVirtual().name("laco-da-central").start(() -> laco(sinal));
	}

	private void laco(AtomicBoolean sinal) {
		while (!sinal.get()) {
			try {
				Thread.sleep(intervalo);
			}
			catch (InterruptedException interrompido) {
				return;
			}
			if (sinal.get()) {
				return;
			}
			// A Central é uma por instalação (token no .env) e só existe no PESSOAL, que tem um cliente só: a rotina fica no cliente da instalação
			// de propósito e não percorre os clientes (spec F3, D4)
			var volta = Thread.ofVirtual().name("volta-da-central").unstarted(() -> ContextoDoCliente.executar(instalacao.id(), () -> executar(sinal)));
			voltaEmCurso = volta;
			volta.start();
			try {
				volta.join();
			}
			catch (InterruptedException interrompido) {
				// A volta segue sozinha: o desligamento dá o prazo a ela
				return;
			}
		}
	}

	private void executar(AtomicBoolean sinal) {
		try {
			volta(sinal);
		}
		catch (CancellationException cancelada) {
			// O desligamento interrompeu a volta: o aviso é do stop()
		}
		catch (Throwable erro) {
			log.error("Falha ao verificar os lembretes da Central", erro);
		}
	}

	/**
	 * O desligamento do Spring: liga o parar na hora e espera o prazo numa thread própria, para que esta peça e o
	 * DisparoDeLembretes (mesma fase) esperem em paralelo, como o {@code asyncio.gather} do Python.
	 */
	@Override
	public void stop(Runnable callback) {
		rodando = false;
		parar.set(true);
		Thread l = laco;
		if (l != null) {
			l.interrupt();
		}
		Thread.ofPlatform().name("desligamento-da-central").start(() -> {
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
		parar.set(true);
		Thread l = laco;
		if (l != null) {
			l.interrupt();
			try {
				l.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
			laco = null;
		}
		Thread volta = voltaEmCurso;
		voltaEmCurso = null;
		if (volta == null || !volta.isAlive()) {
			return;
		}
		try {
			if (volta.join(prazoNoDesligamento)) {
				return;
			}
			volta.interrupt();
			log.warn("A volta dos lembretes da Central não terminou em " + prazo() + " s e foi cancelada");
			volta.join(Duration.ofSeconds(10));
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
	}

	/** O {@code %s} do prazo no Python: {@code 20} ou {@code 0.1}. */
	private String prazo() {
		long ms = prazoNoDesligamento.toMillis();
		return ms % 1000 == 0 ? String.valueOf(ms / 1000) : String.valueOf(ms / 1000.0);
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		// A mesma do DisparoDeLembretes: sobe por último e, no desligamento, para primeiro
		return Integer.MAX_VALUE - 1000;
	}
}
