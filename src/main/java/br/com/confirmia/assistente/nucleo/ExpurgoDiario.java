package br.com.confirmia.assistente.nucleo;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * O expurgo diário (expurgar_diariamente, py:main.py:68-112, spec 18b D7): roda na subida e depois a cada 24 h (pelo
 * {@link Monotonico}). As partes são dos módulos ({@link ParteDoExpurgo}, spec 23b D2): cada uma vai no seu try, e uma que falha loga o
 * ERROR dela sem impedir as outras. As da Central só existem no PESSOAL e a da assistente técnica, só no ATENDIMENTO (o bean é do perfil).
 */
@Component
public class ExpurgoDiario implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(ExpurgoDiario.class);
	private static final Duration INTERVALO = Duration.ofHours(24);

	private final List<ParteDoExpurgo> partes;
	private final Monotonico monotonico;
	private final boolean ligado;
	private final ClienteDaInstalacao instalacao;
	private volatile Thread laco;

	ExpurgoDiario(List<ParteDoExpurgo> partes, Monotonico monotonico, @Value("${assistente.expurgo.tarefas-de-fundo:true}") boolean ligado,
			ClienteDaInstalacao instalacao) {
		this.partes = partes;
		this.monotonico = monotonico;
		this.ligado = ligado;
		this.instalacao = instalacao;
	}

	/**
	 * Um ciclo: cada parte registrada pelos módulos (dedupe do webhook, lembretes e revisões da Central, log_servidor e o histórico da
	 * assistente técnica, na ordem do {@code @Order}), cada uma no seu try.
	 */
	public void ciclo() {
		for (ParteDoExpurgo parte : partes) {
			try {
				parte.expurgar().ifPresent(log::info);
			}
			catch (Exception erro) {
				log.error(parte.mensagemDeFalha(), erro);
			}
		}
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				// O prazo conta do começo do ciclo: no PostgreSQL as partes levam milissegundos e o relógio podia andar no meio delas
				long proximo = monotonico.nanos() + INTERVALO.toNanos();
				// F3: percorrer os clientes (até lá, só o cliente da instalação, spec F2, D14)
				ContextoDoCliente.executar(instalacao.id(), this::ciclo);
				while (monotonico.nanos() < proximo) {
					Thread.sleep(100);
				}
			}
		}
		catch (InterruptedException desligando) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public void start() {
		if (ligado && laco == null) {
			var nova = new Thread(this::rodar, "expurgo-diario");
			nova.setDaemon(true);
			laco = nova;
			nova.start();
		}
	}

	@Override
	public void stop() {
		Thread atual = laco;
		laco = null;
		if (atual != null) {
			atual.interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return laco != null;
	}

	@Override
	public int getPhase() {
		// A mesma dos outros laços do processo: sobe por último e, no desligamento, para primeiro
		return Integer.MAX_VALUE - 1000;
	}
}
