package br.com.confirmia.assistente.nucleo;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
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
	private final PercursoDosClientes percurso;
	private volatile Thread laco;

	ExpurgoDiario(List<ParteDoExpurgo> partes, Monotonico monotonico, @Value("${assistente.expurgo.tarefas-de-fundo:true}") boolean ligado,
			PercursoDosClientes percurso) {
		this.partes = partes;
		this.monotonico = monotonico;
		this.ligado = ligado;
		this.percurso = percurso;
	}

	/**
	 * Um ciclo: as partes de negócio (dedupe do webhook, lembretes e revisões da Central, histórico da assistente técnica, na ordem do
	 * {@code @Order}) rodam em <b>cada</b> cliente, inclusive suspenso e encerrado (o prazo de guarda vale para quem saiu, F3 D3); as globais
	 * ({@link ParteDoExpurgo#global()}, como o {@code log_servidor}) rodam uma vez. Cada parte no seu try: uma que falha loga o ERROR dela
	 * (com o cliente) sem impedir as outras.
	 */
	public void ciclo() {
		try {
			percurso.paraCada(Alcance.TODOS, "expurgo diário", cliente -> {
				for (ParteDoExpurgo parte : partes) {
					if (!parte.global() && !parte.daCamada()) {
						executar(parte, " (cliente " + cliente + ")");
					}
				}
			});
		}
		catch (CancellationException desligando) {
			throw desligando;
		}
		catch (RuntimeException erro) {
			// Falhou ao listar os clientes: as partes globais não dependem da lista e rodam mesmo assim
			log.error("Falha no expurgo diário (ao listar os clientes)", PercursoDosClientes.semMensagem(erro));
		}
		for (ParteDoExpurgo parte : partes) {
			if (parte.daCamada()) {
				// A parte da camada da equipe abre a própria camada: nenhum contexto ligado aqui
				executar(parte, "");
			}
			else if (parte.global()) {
				ContextoDoCliente.global(() -> {
					executar(parte, "");
					return null;
				});
			}
		}
	}

	private static void executar(ParteDoExpurgo parte, String deQuem) {
		try {
			parte.expurgar().ifPresent(mensagem -> log.info(mensagem + deQuem));
		}
		catch (Exception erro) {
			log.error(parte.mensagemDeFalha() + deQuem, PercursoDosClientes.semMensagem(erro));
		}
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				// O prazo conta do começo do ciclo: no PostgreSQL as partes levam milissegundos e o relógio podia andar no meio delas
				long proximo = monotonico.nanos() + INTERVALO.toNanos();
				try {
					ciclo();
				}
				catch (CancellationException desligando) {
					return;
				}
				catch (RuntimeException erro) {
					log.error("Falha no expurgo diário", PercursoDosClientes.semMensagem(erro));
				}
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
