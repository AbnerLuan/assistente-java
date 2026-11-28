package br.com.confirmia.assistente.suporte;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.LeituraDoResumo;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.ResumoDoCliente;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.suporte.alertas.AlertasDaEquipe;

/**
 * A fotografia dos clientes (spec Suporte, S1, D2): a cada {@code assistente.suporte.fotografia.intervalo} percorre todos os clientes
 * ({@link PercursoDosClientes#paraCada}, sem o contexto de um cliente vazar para o de outro), mede cada um dentro do contexto dele ({@link LeituraDoResumo}) e, <b>depois</b> do
 * percurso, grava os resumos na camada da equipe (a camada não se abre dentro de um cliente). A falha de um cliente grava só o {@code erro_em} dele e o percurso segue: o log
 * leva a tarefa e o id, nunca a mensagem (o percurso loga assim). Só com a chave ligada.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
@EnableConfigurationProperties(PropriedadesDoSuporte.class)
public class FotografiaDosClientes implements SmartLifecycle {

	static final String TAREFA = "fotografia dos clientes";
	private static final Logger log = LoggerFactory.getLogger(FotografiaDosClientes.class);

	/** Como terminou uma volta: quantos clientes foram fotografados e em quantos a leitura ou a gravação falhou. */
	public record Volta(int fotografados, int falhas) {
	}

	private final PercursoDosClientes percurso;
	private final LeituraDoResumo leitura;
	private final ResumosDosClientes resumos;
	private final Monotonico monotonico;
	private final PropriedadesDoSuporte propriedades;
	private final @Nullable AlertasDaEquipe alertas;
	private volatile @Nullable Thread laco;

	FotografiaDosClientes(PercursoDosClientes percurso, LeituraDoResumo leitura, ResumosDosClientes resumos, Monotonico monotonico,
			PropriedadesDoSuporte propriedades, ObjectProvider<AlertasDaEquipe> alertas) {
		this.percurso = percurso;
		this.leitura = leitura;
		this.resumos = resumos;
		this.monotonico = monotonico;
		this.propriedades = propriedades;
		// Só existe com assistente.suporte.alertas.ativo (S4)
		this.alertas = alertas.getIfAvailable();
	}

	/** Uma volta em todos os clientes (qualquer situação). */
	public Volta voltar() {
		Map<Long, ResumoDoCliente.Medidas> medidas = new ConcurrentHashMap<>();
		var falhos = ConcurrentHashMap.<Long>newKeySet();
		percurso.paraCada(Alcance.TODOS, TAREFA, cliente -> {
			try {
				medidas.put(cliente.valor(), leitura.medir());
			}
			catch (RuntimeException erro) {
				falhos.add(cliente.valor());
				throw erro;
			}
		});
		int fotografados = 0;
		for (var par : medidas.entrySet()) {
			try {
				resumos.gravar(par.getKey(), par.getValue());
				fotografados++;
			}
			catch (RuntimeException erro) {
				falhos.add(par.getKey());
				log.error("Tarefa {}: falha ao gravar a fotografia do cliente {}", TAREFA, par.getKey(), PercursoDosClientes.semMensagem(erro));
			}
		}
		for (long id : falhos) {
			try {
				resumos.marcarErro(id);
			}
			catch (RuntimeException erro) {
				log.error("Tarefa {}: falha ao marcar o erro do cliente {}", TAREFA, id, PercursoDosClientes.semMensagem(erro));
			}
		}
		log.info("Tarefa {}: {} cliente(s) fotografado(s), {} com falha", TAREFA, fotografados, falhos.size());
		avisarAEquipe();
		return new Volta(fotografados, falhos.size());
	}

	/** Ao fim da volta, os alertas por e-mail (S4, desligados por padrão): uma falha deles nunca estraga a fotografia que já foi gravada. */
	private void avisarAEquipe() {
		if (alertas == null) {
			return;
		}
		try {
			alertas.avaliar();
		}
		catch (RuntimeException erro) {
			log.error("Tarefa {}: falha nos alertas da equipe", TAREFA, PercursoDosClientes.semMensagem(erro));
		}
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				long proximo = monotonico.nanos() + propriedades.fotografia().intervalo().toNanos();
				try {
					voltar();
				}
				catch (CancellationException desligando) {
					return;
				}
				catch (RuntimeException erro) {
					// Falhou ao listar os clientes: a próxima volta tenta de novo
					log.error("Tarefa {}: falha na volta", TAREFA, PercursoDosClientes.semMensagem(erro));
				}
				while (monotonico.nanos() < proximo) {
					Thread.sleep(Duration.ofMillis(100));
				}
			}
		}
		catch (InterruptedException desligando) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public void start() {
		if (propriedades.fotografia().tarefasDeFundo() && laco == null) {
			var nova = new Thread(this::rodar, "fotografia-dos-clientes");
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
