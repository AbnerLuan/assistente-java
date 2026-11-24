package br.com.confirmia.assistente.nucleo;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.assistente.AssistenteTecnica;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.central.RepositorioDaCentral;
import br.com.confirmia.assistente.logs.RepositorioDeLogs;
import br.com.confirmia.assistente.webhook.BancoDoWebhook;

/**
 * O expurgo diário (expurgar_diariamente, py:main.py:68-112, spec 18b D7): roda na subida e depois a cada 24 h (pelo
 * {@link Monotonico}). Cada parte vai no seu try: uma que falha loga o ERROR dela e não impede as outras. As reservas da Central só
 * existem no PESSOAL (o repositório é do perfil); a assistente técnica, só no ATENDIMENTO (spec 21b, o bean é do perfil).
 */
@Component
public class ExpurgoDiario implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(ExpurgoDiario.class);
	private static final Duration INTERVALO = Duration.ofHours(24);

	private final BancoDoWebhook webhook;
	private final RepositorioDeLogs logs;
	private final ObjectProvider<RepositorioDaCentral> central;
	private final ObjectProvider<AssistenteTecnica> assistente;
	private final Monotonico monotonico;
	private final boolean ligado;
	private volatile Thread laco;

	ExpurgoDiario(BancoDoWebhook webhook, RepositorioDeLogs logs, ObjectProvider<RepositorioDaCentral> central,
			ObjectProvider<AssistenteTecnica> assistente, Monotonico monotonico,
			@Value("${assistente.expurgo.tarefas-de-fundo:true}") boolean ligado) {
		this.webhook = webhook;
		this.logs = logs;
		this.central = central;
		this.assistente = assistente;
		this.monotonico = monotonico;
		this.ligado = ligado;
	}

	/**
	 * Um ciclo: dedupe do webhook, lembretes e revisões da Central (só PESSOAL), log_servidor e o histórico da assistente técnica
	 * (só ATENDIMENTO, 90 dias), cada parte no seu try.
	 */
	public void ciclo() {
		try {
			var apagados = webhook.expurgarDedupe();
			log.info("Expurgo: {} evento(s) do webhook e {} envio(s) antigos apagados", apagados.eventos(), apagados.envios());
		}
		catch (Exception erro) {
			log.error("Falha no expurgo diário", erro);
		}
		RepositorioDaCentral reservas = central.getIfAvailable();
		if (reservas != null) {
			try {
				int lembretes = reservas.expurgarLembretes();
				if (lembretes > 0) {
					log.info("Expurgo: {} lembrete(s) da Central antigos apagados", lembretes);
				}
			}
			catch (Exception erro) {
				log.error("Falha no expurgo diário dos lembretes da Central", erro);
			}
			try {
				int revisoes = reservas.expurgarRevisoes();
				if (revisoes > 0) {
					log.info("Expurgo: {} revisão(ões) da Central antigas apagadas", revisoes);
				}
			}
			catch (Exception erro) {
				log.error("Falha no expurgo diário das revisões da Central", erro);
			}
		}
		try {
			int antigos = logs.expurgar();
			if (antigos > 0) {
				log.info("Expurgo: {} registro(s) de log antigos apagados", antigos);
			}
		}
		catch (Exception erro) {
			log.error("Falha no expurgo diário dos logs do servidor", erro);
		}
		AssistenteTecnica tecnica = assistente.getIfAvailable();
		if (tecnica != null) {
			try {
				int perguntas = tecnica.expurgar();
				if (perguntas > 0) {
					log.info("Expurgo: {} mensagem(ns) da assistente técnica antigas apagadas", perguntas);
				}
			}
			catch (Exception erro) {
				log.error("Falha no expurgo diário da assistente técnica", erro);
			}
		}
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				ciclo();
				long proximo = monotonico.nanos() + INTERVALO.toNanos();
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
