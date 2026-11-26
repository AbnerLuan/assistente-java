package br.com.confirmia.assistente.webhook;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;

/**
 * O reprocesso do webhook "pelo menos uma vez" (spec F3, F3c, D16): na subida e a cada {@code assistente.webhook.reprocesso.intervalo} (60 s),
 * em cada cliente ativo, toma por compare-and-set os eventos {@code recebido} cuja última tentativa passou do prazo (10 min) e os põe na fila da
 * conversa pelo mesmo caminho do receptor. Só o banco decide quem toma: duas instâncias (ou o laço e a reentrega da Evolution) não tratam o mesmo
 * evento duas vezes. Ligado por {@code assistente.webhook.reprocesso.tarefas-de-fundo} (padrão true; false nos testes, que chamam {@link #ciclo}).
 * Nunca vai para o log o corpo do evento (conteúdo de conversa).
 */
@Component
class ReprocessoDoWebhook implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(ReprocessoDoWebhook.class);
	/** Quantos vencidos um cliente trata por volta: o resto fica para a seguinte, sem monopolizar o laço. */
	private static final int POR_VOLTA = 100;

	private final CaixaDoWebhook caixa;
	private final ReceptorDoWebhook receptor;
	private final BancoDoWebhook banco;
	private final PercursoDosClientes percurso;
	private final Duration intervalo;
	private final boolean ligado;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	ReprocessoDoWebhook(CaixaDoWebhook caixa, ReceptorDoWebhook receptor, BancoDoWebhook banco, PercursoDosClientes percurso,
			@Value("${assistente.webhook.reprocesso.intervalo:60s}") Duration intervalo,
			@Value("${assistente.webhook.reprocesso.tarefas-de-fundo:true}") boolean ligado) {
		this.caixa = caixa;
		this.receptor = receptor;
		this.banco = banco;
		this.percurso = percurso;
		this.intervalo = intervalo;
		this.ligado = ligado;
	}

	/** Uma volta, em cada cliente ativo. Devolve quantos eventos tomou e pôs na fila. */
	int ciclo() {
		int[] enfileirados = {0};
		percurso.paraCada(Alcance.ATIVOS, "reprocesso do webhook", cliente -> enfileirados[0] += reprocessarVencidos());
		return enfileirados[0];
	}

	private int reprocessarVencidos() {
		int enfileirados = 0;
		for (BancoDoWebhook.Vencido vencido : caixa.vencidos(POR_VOLTA)) {
			if (Thread.currentThread().isInterrupted()) {
				throw new CancellationException("reprocesso do webhook interrompido");
			}
			CaixaDoWebhook.Caixa tomada = caixa.tomar(vencido);
			if (tomada == null) {
				continue; // outro tomou (compare-and-set), ou as tentativas acabaram (falhou)
			}
			if (reenfileirar(vencido, tomada)) {
				enfileirados++;
			}
		}
		return enfileirados;
	}

	private boolean reenfileirar(BancoDoWebhook.Vencido vencido, CaixaDoWebhook.Caixa tomada) {
		try {
			var numero = banco.numeroPorId(vencido.numeroId()).orElse(null);
			if (numero == null || !numero.ativo()) {
				// Número desativado depois da chegada: o receptor também o ignoraria. Terminou
				caixa.marcar(tomada, Desfecho.TRATADO);
				return false;
			}
			if (vencido.corpo() == null) {
				log.error("Evento {} da caixa do webhook sem corpo para reprocessar", vencido.waMsgId());
				caixa.marcar(tomada, Desfecho.FALHOU);
				return false;
			}
			log.info("Webhook: evento {} do número {} reprocessado (tentativa {})", vencido.waMsgId(), numero.id(), tomada.tentativas());
			// A marca de suspenso é a da chegada do evento: reativado depois, ele continua só gravado (spec F4, D14)
			ContextoDoCliente.comSuspenso(vencido.suspenso(), () -> {
				receptor.despachar(numero, ReceptorDoWebhook.lerCorpo(vencido.corpo()), tomada, true);
				return null;
			});
			return true;
		}
		catch (RuntimeException erro) {
			// A fila ou o executor recusaram (desligamento) ou o corpo não se lê: o evento fica 'recebido' e a próxima volta o toma de novo
			if (CaixaDoWebhook.deDesligamento(erro)) {
				caixa.devolver(tomada);
				return false;
			}
			log.error("Falha ao reprocessar o evento {} da caixa do webhook", vencido.waMsgId(), PercursoDosClientes.semMensagem(erro));
			return false;
		}
	}

	@Override
	public synchronized void start() {
		if (!ligado || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-do-reprocesso-do-webhook").start(this::rodar);
	}

	/** Logo na subida e depois a cada intervalo; o laço nunca morre por exceção (loga e segue). */
	private void rodar() {
		while (rodando) {
			try {
				ciclo();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (Exception erro) {
				log.error("Webhook: falha na volta do reprocesso", PercursoDosClientes.semMensagem(erro));
			}
			try {
				Thread.sleep(intervalo);
			}
			catch (InterruptedException interrompido) {
				return;
			}
		}
	}

	@Override
	public void stop(Runnable callback) {
		rodando = false;
		Thread atual = laco;
		if (atual != null) {
			atual.interrupt();
		}
		Thread.ofPlatform().name("desligamento-do-reprocesso-do-webhook").start(() -> {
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
		Thread atual = laco;
		laco = null;
		if (atual == null) {
			return;
		}
		atual.interrupt();
		try {
			atual.join(Duration.ofSeconds(5));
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
		// A mesma dos outros laços do processo: sobe por último e, no desligamento, para primeiro (antes de a drenagem do webhook fechar a fila)
		return Integer.MAX_VALUE - 1000;
	}
}
