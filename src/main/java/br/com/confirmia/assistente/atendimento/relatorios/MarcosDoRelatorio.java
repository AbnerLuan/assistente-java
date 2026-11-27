package br.com.confirmia.assistente.atendimento.relatorios;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.Map;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.relatorios.infra.RepositorioDeRelatorios;
import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.InicioDoTeste;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * Emite sozinha os relatórios do teste (dias 3, 10 e 20, R2) e o mensal (R4), a cada 1 h (spec R, D5 e D6). Lê na camada da equipe só a lista (cliente, início do teste),
 * sai dela e, para cada cliente ativo, emite no contexto dele pelo {@link PercursoDosClientes} (tarefa do sistema, não acesso de membro: não vai à auditoria). A falha de
 * um cliente não impede os outros e é tentada de novo na volta seguinte (log com a tarefa e o id, sem mensagem). Idempotente pelos índices únicos da V21: duas voltas, ou duas
 * instâncias, emitem o mesmo relatório uma vez. Não envia nada a ninguém (D11): nem WhatsApp, nem e-mail. Sobe com a chave dos relatórios e a de marcos ou a do mensal.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnExpression("${assistente.relatorios.ativo:false} and (${assistente.relatorios.marcos.ativo:false} or ${assistente.relatorios.mensal.ativo:false})")
public class MarcosDoRelatorio implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(MarcosDoRelatorio.class);
	private static final Duration INTERVALO = Duration.ofHours(1);
	private static final String TAREFA = "relatórios";

	private final InicioDoTeste inicioDoTeste;
	private final PercursoDosClientes percurso;
	private final Relatorios relatorios;
	private final RepositorioDeRelatorios repositorio;
	private final Clock relogio;
	private final ClienteDaInstalacao instalacao;
	private final Monotonico monotonico;
	private final boolean marcos;
	private final boolean mensal;
	private final LocalTime hora;
	private final boolean laco;
	private volatile @Nullable Thread thread;

	MarcosDoRelatorio(InicioDoTeste inicioDoTeste, PercursoDosClientes percurso, Relatorios relatorios, RepositorioDeRelatorios repositorio, Clock relogio,
			ClienteDaInstalacao instalacao,
			Monotonico monotonico, @Value("${assistente.relatorios.marcos.ativo:false}") boolean marcos,
			@Value("${assistente.relatorios.mensal.ativo:false}") boolean mensal, @Value("${assistente.relatorios.marcos.hora:07:00}") String hora,
			@Value("${assistente.relatorios.tarefas-de-fundo:true}") boolean laco) {
		this.inicioDoTeste = inicioDoTeste;
		this.percurso = percurso;
		this.relatorios = relatorios;
		this.repositorio = repositorio;
		this.relogio = relogio;
		this.instalacao = instalacao;
		this.monotonico = monotonico;
		this.marcos = marcos;
		this.mensal = mensal;
		this.hora = LocalTime.parse(hora);
		this.laco = laco;
	}

	/** Uma volta: emite o que venceu e ainda não foi emitido, em cada cliente ativo com início do teste. */
	public PercursoDosClientes.Resultado volta() {
		Map<Long, InicioDoTeste.Teste> testes = inicioDoTeste.dosClientes();
		LocalDateTime agora = LocalDateTime.now(relogio);
		return percurso.paraCada(Alcance.ATIVOS, TAREFA, cliente -> {
			InicioDoTeste.Teste teste = testes.get(cliente.valor());
			// O cliente da instalação é a operação, não uma clínica em teste: nunca recebe marco nem mensal, mesmo com aprovado_em
			if (teste != null && cliente.valor() != instalacao.id().valor()) {
				emitirDoCliente(teste, agora);
			}
		});
	}

	private void emitirDoCliente(InicioDoTeste.Teste teste, LocalDateTime agora) {
		if (marcos) {
			var emitidos = repositorio.marcosEmitidos();
			for (Marco marco : Marco.values()) {
				// A manhã seguinte ao último dia do período, na hora configurada: o dia está fechado. Atrasado, emite com o período do marco, não o de hoje
				if (!emitidos.contains(marco.tipo()) && !agora.isBefore(marco.emitirAPartirDe(teste.inicio()).atTime(hora))) {
					relatorios.emitir(marco.tipo(), marco.periodo(teste.inicio()), marco.abertura(), Relatorios.DO_SISTEMA);
				}
			}
		}
		if (mensal) {
			emitirOMensal(teste, agora);
		}
	}

	/** O mês anterior, a partir da hora do dia 1; atrasado, na primeira volta, com o período do mês que fechou. */
	private void emitirOMensal(InicioDoTeste.Teste teste, LocalDateTime agora) {
		LocalDate hoje = agora.toLocalDate();
		if (hoje.getDayOfMonth() == 1 && agora.toLocalTime().isBefore(hora)) {
			return;
		}
		YearMonth mes = YearMonth.from(hoje).minusMonths(1);
		PeriodoDoMes.periodo(mes, PeriodoDoMes.fimDoTeste(teste.inicio(), teste.fimDaAssinatura())).ifPresent(periodo -> {
			if (!repositorio.mensalEmitido(periodo.desde())) {
				relatorios.emitir(Relatorios.TIPO_MENSAL, periodo, null, Relatorios.DO_SISTEMA);
			}
		});
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				long proximo = monotonico.nanos() + INTERVALO.toNanos();
				try {
					volta();
				}
				catch (CancellationException desligando) {
					return;
				}
				catch (RuntimeException erro) {
					// A lista de clientes não veio (camada da equipe ou banco): tenta de novo na volta seguinte
					log.error("Tarefa {}: falha ao listar os clientes; tenta na volta seguinte", TAREFA, PercursoDosClientes.semMensagem(erro));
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
			var nova = new Thread(this::rodar, "relatorios-marcos");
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
		// A mesma dos outros laços do processo: sobe por último e, no desligamento, para primeiro
		return Integer.MAX_VALUE - 1000;
	}
}
