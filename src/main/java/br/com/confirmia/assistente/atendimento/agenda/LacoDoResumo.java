package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** A volta de 60 s do resumo da manhã (AG7, DG7.9) e a recuperação dos comandos do grupo na subida (DG7.3, CAG7.12). Só sobe com a chave geral da agenda e as tarefas de fundo ligadas. */
@Component
@EnableConfigurationProperties(PropriedadesDasTarefasDoAtendimento.class)
@NoPerfilAtendimento
class LacoDoResumo implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDoResumo.class);
	static final Duration INTERVALO = Duration.ofSeconds(60);

	private final PortaoDaAgenda portao;
	private final ResumoDaManha resumo;
	private final RecuperacaoDosComandosDoGrupo recuperacao;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;
	private final java.time.Clock relogio;

	LacoDoResumo(PortaoDaAgenda portao, ResumoDaManha resumo, RecuperacaoDosComandosDoGrupo recuperacao, PropriedadesDasTarefasDoAtendimento tarefas,
			java.time.Clock relogio) {
		this.relogio = relogio;
		this.portao = portao;
		this.resumo = resumo;
		this.recuperacao = recuperacao;
		this.tarefasDeFundo = tarefas.tarefasDeFundo();
	}

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !portao.chaveLigada() || rodando) {
			return;
		}
		rodando = true;
		// Só o que estava aberto antes desta subida é de uma queda; um comando em curso (aberto depois) nunca é recuperado
		var subida = relogio.instant();
		laco = Thread.ofVirtual().name("laco-do-resumo-da-agenda").start(ContextoDoCliente.propagar(() -> rodar(subida)));
	}

	private void rodar(java.time.Instant subida) {
		try {
			recuperacao.recuperarEmCadaCliente(subida);
		}
		catch (CancellationException parando) {
			return;
		}
		catch (RuntimeException erro) {
			log.error("Agenda: falha ao recuperar os comandos do grupo", PercursoDosClientes.semMensagem(erro));
		}
		while (rodando) {
			try {
				resumo.voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Agenda: falha no laço do resumo", PercursoDosClientes.semMensagem(erro));
			}
			try {
				Thread.sleep(INTERVALO);
			}
			catch (InterruptedException interrompido) {
				return;
			}
		}
	}

	@Override
	public synchronized void stop() {
		rodando = false;
		Thread t = laco;
		laco = null;
		if (t != null) {
			t.interrupt();
			try {
				t.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 1000;
	}
}
