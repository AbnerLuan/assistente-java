package br.com.confirmia.assistente.webhook;

import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;

import tools.jackson.databind.JsonNode;

/**
 * A caixa de entrada do webhook (spec F3, F3c, D16): o evento de mensagem é gravado antes do {@code 200} e marcado {@code tratado} só depois de
 * tratado, então a queda do processo ou a falha do tratamento não perdem a mensagem (o reprocesso retoma). A política (prazo, tentativas, teto do
 * corpo) mora aqui; o SQL, no {@link BancoDoWebhook}. O corpo tem conteúdo de conversa: nunca vai para o log.
 */
@Component
class CaixaDoWebhook {

	private static final Logger log = LoggerFactory.getLogger(CaixaDoWebhook.class);

	/** O evento que está na caixa: a tentativa que está rodando (1 na chegada) diz se esta é a última. */
	record Caixa(long numeroId, String waMsgId, int tentativas, boolean suspenso) {

		/** Reprocesso (reentrega ou laço): o evento já foi tentado antes. */
		boolean reprocesso() {
			return tentativas > 1;
		}
	}

	/** O que a chegada decidiu: ignorar, ou tratar (com a caixa, ou sem ela quando o evento não pôde ser guardado: "no máximo uma vez"). */
	record Recebimento(boolean tratar, @Nullable Caixa caixa) {

		static final Recebimento IGNORAR = new Recebimento(false, null);
	}

	private final BancoDoWebhook banco;
	private final Duration prazo;
	private final int tentativas;
	private final long corpoMaximo;

	CaixaDoWebhook(BancoDoWebhook banco, @Value("${assistente.webhook.reprocesso.prazo:10m}") Duration prazo,
			@Value("${assistente.webhook.reprocesso.tentativas:3}") int tentativas,
			@Value("${assistente.webhook.corpo-maximo:256KB}") DataSize corpoMaximo) {
		this.banco = banco;
		this.prazo = prazo;
		this.tentativas = tentativas;
		this.corpoMaximo = corpoMaximo.toBytes();
	}

	/**
	 * O SQLSTATE da causa, para o log: a mensagem do PostgreSQL traz trecho do corpo ("Onde: JSON data, line 1: ...") e o corpo é conteúdo de
	 * conversa (garantia 4). Só o tipo, o SQLSTATE e a pilha vão para o log.
	 */
	static String sqlState(Throwable erro) {
		for (Throwable t = erro; t != null; t = t.getCause()) {
			if (t instanceof java.sql.SQLException sql && sql.getSQLState() != null) {
				return sql.getSQLState();
			}
		}
		return "-";
	}

	/** Desligamento ou interrupção (fila fechada, executor recusando, shutdownNow): não conta como falha do evento. */
	static boolean deDesligamento(Throwable erro) {
		if (Thread.currentThread().isInterrupted()) {
			return true;
		}
		for (Throwable t = erro; t != null; t = t.getCause()) {
			if (t instanceof java.util.concurrent.RejectedExecutionException || t instanceof java.util.concurrent.CancellationException
					|| t instanceof InterruptedException || t instanceof java.nio.channels.ClosedByInterruptException) {
				return true;
			}
		}
		return false;
	}

	/** Devolve a tentativa gasta (e a vez no reprocesso): o evento segue {@code recebido} e a volta seguinte o toma de novo. Nunca lança. */
	void devolver(Caixa caixa) {
		try {
			banco.devolverTentativa(caixa.numeroId(), caixa.waMsgId(), caixa.tentativas());
			log.warn("Evento {} do número {}: tratamento cortado pelo desligamento, a tentativa {} foi devolvida", caixa.waMsgId(), caixa.numeroId(),
					caixa.tentativas());
		}
		catch (RuntimeException erro) {
			log.error("Falha ao devolver a tentativa do evento {} (SQLSTATE {})", caixa.waMsgId(), sqlState(erro), PercursoDosClientes.semMensagem(erro));
		}
	}

	Duration prazo() {
		return prazo;
	}

	/**
	 * A chegada de um {@code messages.upsert} com {@code key.id}, no cliente do contexto. Nunca lança: banco fora do ar vira {@code ERROR} e o
	 * tratamento em memória, como antes da F3c (melhor tentar que perder).
	 */
	Recebimento receber(long numeroId, String waMsgId, JsonNode corpo, int bytes) {
		try {
			if (bytes > corpoMaximo) {
				// Não cabe na caixa: sem corpo para reprocessar, entra já tratado (só o dedupe) e segue "no máximo uma vez"
				log.warn("Evento {} da caixa do webhook com {} bytes, acima do teto de {}: não é guardado para reprocesso", waMsgId, bytes, corpoMaximo);
				return banco.registrarEvento(numeroId, waMsgId) ? new Recebimento(true, null) : Recebimento.IGNORAR;
			}
			var chegada = banco.receberEvento(numeroId, waMsgId, corpo.toString(), prazo, tentativas, ContextoDoCliente.suspenso());
			return chegada.tratar() ? new Recebimento(true, new Caixa(numeroId, waMsgId, chegada.tentativas(), chegada.suspenso())) : Recebimento.IGNORAR;
		}
		catch (RuntimeException erro) {
			log.error("Falha ao gravar o evento {} na caixa do webhook (SQLSTATE {}); segue só em memória", waMsgId, sqlState(erro),
					PercursoDosClientes.semMensagem(erro));
			// Falha determinística (corpo que o jsonb recusa, por exemplo): ao menos o dedupe, sem corpo, para a reentrega não tratar duas vezes
			// (garantia 6). Se o registro também falha, segue como antes
			try {
				return banco.registrarEvento(numeroId, waMsgId) ? new Recebimento(true, null) : Recebimento.IGNORAR;
			}
			catch (RuntimeException semDedupe) {
				log.error("Falha ao registrar o dedupe do evento {} (SQLSTATE {}); segue sem dedupe", waMsgId, sqlState(semDedupe),
						PercursoDosClientes.semMensagem(semDedupe));
				return new Recebimento(true, null);
			}
		}
	}

	/** Marca o fim do tratamento. Nunca lança: o evento já foi tratado, e uma falha aqui só o deixa para o reprocesso (idempotente, D17). */
	void marcar(@Nullable Caixa caixa, Desfecho desfecho) {
		if (caixa == null) {
			return;
		}
		try {
			if (desfecho == Desfecho.TRATADO) {
				banco.marcarTratado(caixa.numeroId(), caixa.waMsgId());
			}
			else if (desfecho == Desfecho.INTERROMPIDO) {
				devolver(caixa);
			}
			else if (caixa.tentativas() >= tentativas) {
				banco.marcarFalha(caixa.numeroId(), caixa.waMsgId());
				log.error("Evento {} do número {} falhou nas {} tentativas: marcado como falhou (não será mais tratado)", caixa.waMsgId(),
						caixa.numeroId(), tentativas);
			}
			else {
				log.warn("Evento {} do número {} falhou na tentativa {} de {}: fica para o reprocesso", caixa.waMsgId(), caixa.numeroId(),
						caixa.tentativas(), tentativas);
			}
		}
		catch (RuntimeException erro) {
			log.error("Falha ao marcar o evento {} da caixa do webhook (SQLSTATE {}); fica para o reprocesso", caixa.waMsgId(), sqlState(erro),
					PercursoDosClientes.semMensagem(erro));
		}
	}

	java.util.List<BancoDoWebhook.Vencido> vencidos(int limite) {
		return banco.vencidos(prazo, limite);
	}

	/** Toma o vencido (compare-and-set no banco): a caixa da tentativa tomada, ou null se outro tomou ou esgotou as tentativas. */
	@Nullable
	Caixa tomar(BancoDoWebhook.Vencido vencido) {
		var tomada = banco.tomarVencido(vencido.numeroId(), vencido.waMsgId(), prazo, tentativas);
		return tomada.tentativa() > 0 ? new Caixa(vencido.numeroId(), vencido.waMsgId(), tomada.tentativa(), tomada.suspenso() || vencido.suspenso()) : null;
	}
}
