package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * O reprocesso da caixa do Asaas (spec A, A3, D11 item 5): na subida e a cada {@code assistente.cobranca.webhook.reprocesso.intervalo} (60 s) toma por compare-and-set os eventos
 * {@code recebido} cuja última tentativa passou do prazo (10 min) e os trata. Pega o que o receptor deixou (processo caiu, Asaas fora do ar). No máximo 5 tentativas por evento
 * ({@link TratamentoDoEvento}). Só com a chave do webhook ligada.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.webhook.ativo", havingValue = "true")
public class ReprocessoDoAsaas implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(ReprocessoDoAsaas.class);
	private static final int LOTE = 50;

	private final RepositorioDoAsaas repositorio;
	private final TratamentoDoEvento tratamento;
	private final ConfigDoAsaas config;
	private final Monotonico monotonico;
	private final Duration intervalo;
	private final boolean laco;
	private volatile @Nullable Thread thread;

	ReprocessoDoAsaas(RepositorioDoAsaas repositorio, TratamentoDoEvento tratamento, ConfigDoAsaas config, Monotonico monotonico,
			@Value("${assistente.cobranca.webhook.reprocesso.intervalo:60s}") Duration intervalo,
			@Value("${assistente.cobranca.webhook.reprocesso.tarefas-de-fundo:true}") boolean laco) {
		this.repositorio = repositorio;
		this.tratamento = tratamento;
		this.config = config;
		this.monotonico = monotonico;
		this.intervalo = intervalo;
		this.laco = laco;
	}

	/** Uma volta: quantos eventos vencidos foram tomados e tratados com sucesso. */
	public int volta() {
		var ids = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.vencidos(config.prazoDoReprocesso(), LOTE));
		int tratados = 0;
		for (String id : ids) {
			var tomado = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.tomar(id, config.prazoDoReprocesso()));
			if (tomado.isPresent() && tratamento.executar(tomado.get())) {
				tratados++;
			}
		}
		return tratados;
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				long proximo = monotonico.nanos() + intervalo.toNanos();
				try {
					volta();
				}
				catch (CancellationException desligando) {
					return;
				}
				catch (RuntimeException erro) {
					LOG.error("Reprocesso do Asaas: falha na volta; tenta na seguinte", PercursoDosClientes.semMensagem(erro));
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
		if (laco && thread == null) {
			var nova = new Thread(this::rodar, "reprocesso-do-asaas");
			nova.setDaemon(true);
			thread = nova;
			nova.start();
		}
	}

	@Override
	public void stop() {
		Thread atual = thread;
		thread = null;
		if (atual != null) {
			atual.interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return thread != null;
	}

	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 1000;
	}
}
