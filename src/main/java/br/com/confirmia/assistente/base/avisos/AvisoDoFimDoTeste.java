package br.com.confirmia.assistente.base.avisos;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Optional;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.equipe.InicioDoTeste;
import br.com.confirmia.assistente.base.equipe.cobranca.ContasDeTeste;
import br.com.confirmia.assistente.base.equipe.provisionamento.EmailDeLogin;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;

/**
 * O e-mail ao responsável da clínica 3 dias antes do fim do teste (spec J, D1): o termo do teste promete esse aviso. O fim é o {@code teste_ate} da assinatura viva ou,
 * sem ele, o início mais 29 dias ({@link InicioDoTeste}). Sai uma vez só, no dia em que faltam 3 dias, a partir das 09:00 do fuso do relógio (atrasado no mesmo dia, sai
 * na primeira volta depois das 09:00; em outro dia, nunca). Lê na camada da equipe só a lista (cliente, início, fim) e trabalha em cada cliente ativo pelo
 * {@link PercursoDosClientes}: a falha de um não impede os outros. A reserva ({@code aviso_juridico}, V27) e a {@code Idempotency-Key} {@code fim-do-teste:<cliente>} impedem
 * o segundo e-mail; o envio que falha solta a reserva e a volta seguinte tenta de novo. Nunca para o cliente da instalação nem para cliente que não está ativo. Atrás da chave
 * {@code assistente.avisos-juridicos.ativo}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.avisos-juridicos.ativo", havingValue = "true")
public class AvisoDoFimDoTeste implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(AvisoDoFimDoTeste.class);
	private static final Duration INTERVALO = Duration.ofMinutes(5);
	private static final String TAREFA = "avisos jurídicos";
	static final String CHAVE = "fim-do-teste";
	/** Quantos dias antes do último dia do teste o aviso sai. */
	static final int DIAS_ANTES = 3;
	/** O teste dura 30 dias contados do início (o dia 30 é o último) quando a assinatura não tem a data do fim. */
	private static final int DIAS_DO_TESTE = 30;

	private final InicioDoTeste inicioDoTeste;
	private final ContasDeTeste contasDeTeste;
	private final PercursoDosClientes percurso;
	private final RepositorioDeAvisos repositorio;
	private final EnvioDeEmail envio;
	private final DocumentosVigentes termos;
	private final Clock relogio;
	private final ClienteDaInstalacao instalacao;
	private final Monotonico monotonico;
	private final LocalTime hora;
	private final String endereco;
	private final boolean laco;
	private volatile @Nullable Thread thread;

	AvisoDoFimDoTeste(InicioDoTeste inicioDoTeste, ContasDeTeste contasDeTeste, PercursoDosClientes percurso, RepositorioDeAvisos repositorio,
			EnvioDeEmail envio, DocumentosVigentes termos,
			Clock relogio, ClienteDaInstalacao instalacao, Monotonico monotonico, @Value("${assistente.avisos-juridicos.hora:09:00}") String hora,
			@Value("${assistente.conta.endereco-publico:https://app.deuretorno.com.br}") String endereco,
			@Value("${assistente.avisos-juridicos.tarefas-de-fundo:true}") boolean laco) {
		this.inicioDoTeste = inicioDoTeste;
		this.contasDeTeste = contasDeTeste;
		this.percurso = percurso;
		this.repositorio = repositorio;
		this.envio = envio;
		this.termos = termos;
		this.relogio = relogio;
		this.instalacao = instalacao;
		this.monotonico = monotonico;
		this.hora = LocalTime.parse(hora);
		this.endereco = endereco.strip().replaceAll("/+$", "");
		this.laco = laco;
	}

	/** O e-mail pronto de um cliente, reservado na camada dele e ainda por enviar. */
	private record Pendente(long cliente, Email email) {
	}

	/**
	 * Uma volta: avisa os clientes ativos para quem hoje é o dia em que faltam 3 dias e que ainda não foram avisados. Em duas fases, porque o envio conta a cota na camada da
	 * equipe, que não se abre dentro do contexto de um cliente: primeiro, no contexto de cada cliente, lê o responsável e reserva o aviso; depois, fora de qualquer contexto,
	 * envia (e, se o envio de um cliente falha, solta a reserva dele no contexto dele; o seguinte segue).
	 */
	public PercursoDosClientes.Resultado volta() {
		LocalDateTime agora = LocalDateTime.now(relogio);
		if (agora.toLocalTime().isBefore(hora)) {
			return new PercursoDosClientes.Resultado(0, 0);
		}
		LocalDate hoje = agora.toLocalDate();
		var fins = new HashMap<Long, LocalDate>();
		// Spec X, lote 6 (X20): a conta que a equipe marcou como teste não tem fim de teste, então nada a avisar
		var marcadas = contasDeTeste.ids();
		inicioDoTeste.dosClientes().forEach((cliente, teste) -> {
			LocalDate fim = teste.fimDaAssinatura() != null ? teste.fimDaAssinatura() : teste.inicio().plusDays(DIAS_DO_TESTE - 1L);
			// O cliente da instalação é a operação, não uma clínica em teste: nunca recebe o aviso, mesmo com aprovado_em
			if (hoje.equals(fim.minusDays(DIAS_ANTES)) && cliente != instalacao.id().valor() && !marcadas.contains(cliente)) {
				fins.put(cliente, fim);
			}
		});
		// Sem carteiro ou sem cota: nada fica reservado e a volta seguinte do mesmo dia tenta de novo
		if (fins.isEmpty() || !envio.disponivel(Classe.OPERACAO)) {
			return new PercursoDosClientes.Resultado(0, 0);
		}
		var pendentes = new ArrayList<Pendente>();
		var preparo = percurso.paraCada(Alcance.ATIVOS, TAREFA, cliente -> {
			LocalDate fim = fins.get(cliente.valor());
			if (fim != null) {
				preparar(cliente.valor(), fim).ifPresent(pendentes::add);
			}
		});
		int falhas = preparo.falhas();
		for (Pendente pendente : pendentes) {
			falhas += enviar(pendente) ? 0 : 1;
		}
		return new PercursoDosClientes.Resultado(preparo.tratados(), falhas);
	}

	/** No contexto do cliente: o e-mail do responsável e a reserva; vazio se não há e-mail ou se outro já reservou. */
	private Optional<Pendente> preparar(long cliente, LocalDate fim) {
		String login = repositorio.loginDoResponsavel().orElse(null);
		String para = login == null ? null : EmailDeLogin.normalizar(login);
		if (para == null) {
			log.warn("Tarefa {}: o responsável do cliente {} não tem e-mail; nada enviado", TAREFA, cliente);
			return Optional.empty();
		}
		var documento = termos.vigente("termo-do-teste");
		if (documento.isEmpty()) {
			// Sem versão vigente o link do termo seria inventado: nada é enviado nem reservado
			log.warn("Tarefa {}: o termo do teste não tem versão vigente; o aviso do cliente {} não foi enviado", TAREFA, cliente);
			return Optional.empty();
		}
		if (!repositorio.reservar(CHAVE)) {
			return Optional.empty();
		}
		String linkDoTermo = endereco + "/api/conta/termos/termo-do-teste/" + documento.get().versao();
		return Optional.of(new Pendente(cliente, ModelosDeAvisoJuridico.fimDoTeste(para, fim, endereco + "/admin/login", linkDoTermo, CHAVE + ":" + cliente)));
	}

	/** Fora de qualquer contexto: envia; se não sai, solta a reserva no contexto do cliente. Falso se falhou. */
	private boolean enviar(Pendente pendente) {
		try {
			envio.enviar(pendente.email(), Classe.OPERACAO);
			log.info("Tarefa {}: aviso do fim do teste enviado ao cliente {}", TAREFA, pendente.cliente());
			return true;
		}
		catch (CancellationException desligando) {
			throw desligando;
		}
		catch (RuntimeException naoSaiu) {
			// Qualquer falha (provedor, cota, banco): como o EnvioDeEmail só lança antes de entregar, o e-mail não saiu e a reserva se solta; o seguinte segue
			log.error("Tarefa {}: o aviso do fim do teste do cliente {} não saiu; tenta na volta seguinte ({})", TAREFA, pendente.cliente(),
					naoSaiu.getClass().getSimpleName());
			try {
				ContextoDoCliente.executar(new IdDoCliente(pendente.cliente()), () -> repositorio.soltar(CHAVE));
			}
			catch (RuntimeException semSoltar) {
				log.error("Tarefa {}: a reserva do cliente {} não foi solta", TAREFA, pendente.cliente(), PercursoDosClientes.semMensagem(semSoltar));
			}
			return false;
		}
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
			var nova = new Thread(this::rodar, "avisos-juridicos");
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
