package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.atendimento.retomada.LacoDaRetomada;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O agendador dos pedidos ao provedor da instalação (spec 12b): a cada 2 s, as conversas com {@code responder_em} vencido viram um
 * pedido, cada uma na sua thread virtual (o pedido pode levar até 5 min e o laço não espera). É o laço e o ciclo de vida; o que cada
 * tarefa faz está em {@link ProcessamentoDaConversa} e nas classes que ele chama.
 *
 * <ul>
 * <li>Uma conversa nunca tem dois pedidos em aberto: o laço não seleciona a conversa com pedido em aberto nem a que já tem tarefa
 * neste processo, e o índice único {@code ux_pedido_em_aberto} garante no banco. No máximo {@code concorrencia} tarefas ao mesmo
 * tempo, somando as conversas.</li>
 * <li>O lock da conversa só é segurado para preparar o pedido ({@link PreparacaoDoPedido}) e para conferir e enviar
 * ({@link EntregaDaResposta}): nunca durante a chamada ao provedor nem durante o "digitando". Nenhuma conexão do banco fica presa
 * durante HTTP.</li>
 * <li>Sombra: nada é enviado, o resultado fica no banco. Modos reais: antes de enviar, sob o lock e a trava de envio do destino,
 * confere pelos ids de mensagem que ninguém escreveu depois da mensagem pedida ({@link ConferenciaDoEnvio}); o envio e a marcação
 * acontecem sob o mesmo lock, então um pedido nunca é enviado duas vezes. A mensagem enviada fica em {@code mensagem_enviada} antes
 * de soltar o lock (garantia 9).</li>
 * <li>O aviso à equipe sai depois de soltar o lock da conversa: nenhuma thread segura dois locks de conversa.</li>
 * <li>O cancelamento é a interrupção da thread (ADR-009); o HTTP em curso da nuvem é abortado.</li>
 * </ul>
 *
 * É um {@link SmartLifecycle}: na subida (com {@code assistente.atendimento.tarefas-de-fundo}) recupera o que uma queda interrompeu
 * ({@link RecuperacaoNaSubida}) e sobe os laços (realertas e agendador); no desligamento espera o envio em curso e cancela o resto.
 */
@Component
@NoPerfilAtendimento
public class Agendador implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	public static final int INTERVALO_S = 2;
	/** Marca no pedido enquanto as mensagens saem: numa queda nesse meio o pedido nunca é refeito. */
	public static final String ENVIANDO = "enviando";
	/** Pedido respondido e não enviado só é refeito na subida se concluiu há até este prazo. */
	public static final int RECUPERAR_ATE_MIN = 10;
	/** O prazo total do pedido (minutos) mais RECUPERAR_ATE_MIN = 15: constante, não muda com assistente.atendimento.prazo-total. */
	public static final int RECUPERAR_ABERTO_ATE_MIN = (int) (ContratoDaResposta.PRAZO_TOTAL.toMinutes()) + RECUPERAR_ATE_MIN;
	public static final String CHAVE_VIVO = "atendimento_vivo_em";
	public static final int BATIMENTO_S = 30;
	public static final int DIGITANDO_BASE_S = 2;
	public static final int DIGITANDO_CARACTERES_POR_S = 40;
	public static final int DIGITANDO_MAX_S = 8;
	/** Marca da transferência automática com a mensagem ao cliente em curso. */
	public static final String MARCA_AUTOMATICA = "enviando:";

	private final Clock relogio;
	private final ProvedorDoAtendimento provedor;
	private final EstadoDoAgendador memoria;
	private final Realertas realertas;
	private final RecuperacaoDosComandos recuperacaoDosComandos;
	private final RepositorioDePedidos pedidos;
	private final ProcessamentoDaConversa processamento;
	private final RecuperacaoNaSubida recuperacao;
	private final boolean ligado;
	private final Duration esperaNoDesligamento;
	private final br.com.confirmia.assistente.base.tempo.Monotonico monotonico;
	private final PercursoDosClientes percurso;
	private final DivisaoDasVagas divisao;
	private final LacoDaRetomada retomada;
	private volatile boolean rodando;
	private volatile Thread laco;
	private volatile Thread lacoDeRealertas;

	Agendador(Clock relogio, ProvedorDoAtendimento provedor, EstadoDoAgendador memoria, Realertas realertas,
			RecuperacaoDosComandos recuperacaoDosComandos, RepositorioDePedidos pedidos, ProcessamentoDaConversa processamento,
			RecuperacaoNaSubida recuperacao, @Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean ligado,
			@Value("${assistente.atendimento.espera-envio-no-desligamento:15s}") Duration esperaNoDesligamento,
			br.com.confirmia.assistente.base.tempo.Monotonico monotonico, PercursoDosClientes percurso, DivisaoDasVagas divisao,
			LacoDaRetomada retomada) {
		this.relogio = relogio;
		this.provedor = provedor;
		this.memoria = memoria;
		this.realertas = realertas;
		this.recuperacaoDosComandos = recuperacaoDosComandos;
		this.pedidos = pedidos;
		this.processamento = processamento;
		this.recuperacao = recuperacao;
		this.ligado = ligado;
		this.esperaNoDesligamento = esperaNoDesligamento;
		this.monotonico = monotonico;
		this.percurso = percurso;
		this.divisao = divisao;
		this.retomada = retomada;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	/** O ponto de cancelamento: a thread interrompida (desligamento) para aqui. */
	static void conferirCancelamento() {
		if (Thread.currentThread().isInterrupted()) {
			throw new CancellationException("tarefa do agendador cancelada");
		}
	}

	// --- o que o laço e os testes chamam ---

	/** Grava que o agendador está vivo agora (ou em {@code momento}): o batimento é do processo, não de um cliente (F3, D7). */
	public void bater(@Nullable String momento) {
		recuperacao.bater(momento);
	}

	/** No laço: no primeiro ciclo e depois a cada BATIMENTO_S, no máximo (não escreve a cada 2 s), uma vez por volta (D7). */
	public void baterSePreciso() {
		recuperacao.baterSePreciso();
	}

	/** Avisa a equipe das transferências aplicadas pela recuperação (uma vez cada), em cada cliente ativo. Devolve quantas avisou. */
	public int avisarRecuperadas() {
		return recuperacao.avisarRecuperadas();
	}

	/** Na subida, antes do primeiro ciclo. Devolve quantos pedidos estavam em aberto ou respondidos sem envio (somando os clientes ativos). */
	public int recuperarInterrompidos() {
		return recuperacao.recuperarInterrompidos();
	}

	/** Uma conversa, do pedido ao envio (ver {@link ProcessamentoDaConversa#processar}). Chamado na thread da tarefa. */
	public void processar(long conversaId, long numeroId, String jid) {
		processamento.processar(conversaId, numeroId, jid);
	}

	/** len(_em_processo). */
	public int ocupadas() {
		return memoria.ocupadas();
	}

	/**
	 * Cria as threads virtuais das conversas vencidas, até as vagas livres, e devolve as criadas. A volta lê as vencidas de cada cliente ativo (cada
	 * leitura no contexto dele) e as intercala pela {@link DivisaoDasVagas} (cota por cliente e rodízio de quem começa): um cliente com muita fila não toma as vagas dos outros
	 * (F3, D6). Cada thread de conversa roda no cliente dela.
	 */
	public List<Thread> ciclo() {
		int livres = provedor.concorrencia() - memoria.ocupadas();
		if (livres <= 0) {
			return List.of();
		}
		var porCliente = new LinkedHashMap<IdDoCliente, List<RepositorioDePedidos.Vencida>>();
		percurso.paraCada(Alcance.ATIVOS, "agendador", cliente -> porCliente.put(cliente, pedidos.vencidas(agora(), livres + memoria.ocupadas())));
		var criadas = new ArrayList<Thread>();
		for (DivisaoDasVagas.Escolha escolha : divisao.escolher(porCliente, livres, provedor.concorrencia())) {
			criadas.add(iniciar(escolha.cliente(), escolha.conversa()));
		}
		return criadas;
	}

	private Thread iniciar(IdDoCliente cliente, RepositorioDePedidos.Vencida linha) {
		Runnable corpo = () -> {
			try {
				processamento.processar(linha.conversaId(), linha.numeroId(), linha.jid());
			}
			catch (CancellationException cancelada) {
				// o desligamento: o pedido já foi marcado
			}
			catch (Throwable erro) {
				log.error("Atendimento: falha na tarefa da conversa {}", linha.conversaId(), erro);
			}
			finally {
				memoria.terminou(Thread.currentThread(), linha.conversaId());
			}
		};
		Runnable noCliente = ContextoDoCliente.executar(cliente, () -> ContextoDoCliente.propagar(corpo));
		Thread tarefa = Thread.ofVirtual().name("agendador-" + linha.conversaId()).unstarted(noCliente);
		memoria.registrarTarefa(tarefa);
		tarefa.start();
		return tarefa;
	}

	// --- ciclo de vida ---

	@Override
	public synchronized void start() {
		if (!ligado || rodando) {
			return;
		}
		rodando = true;
		// A recuperação roda antes de qualquer ciclo (e antes do contexto ficar pronto): cada passo com falha só vai para o log
		recuperarNaSubida();
		laco = Thread.ofVirtual().name("laco-do-agendador").start(this::rodar);
	}

	/** A recuperação da subida em cada cliente ativo: pedidos interrompidos e comandos do colaborador em aberto; cada passo com falha só vai para o log. */
	void recuperarNaSubida() {
		try {
			recuperarInterrompidos();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao recuperar os pedidos interrompidos", erro);
		}
		try {
			percurso.paraCada(Alcance.ATIVOS, "recuperação dos comandos do colaborador", cliente -> recuperacaoDosComandos.recuperar());
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao recuperar os comandos interrompidos", erro);
		}
		try {
			retomada.recuperarNaSubida();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao recuperar as retomadas interrompidas", erro);
		}
	}

	private void rodar() {
		try {
			avisarRecuperadas();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao avisar a equipe das transferências recuperadas", erro);
		}
		// Os realertas (a cada 60 s) num laço à parte: um aviso lento não segura os pedidos
		lacoDeRealertas = Thread.ofVirtual().name("laco-de-realertas").start(this::rodarRealertas);
		while (rodando) {
			try {
				baterSePreciso();
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha ao gravar o batimento do agendador", erro);
			}
			try {
				ciclo();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha no ciclo do agendador", erro);
			}
			if (!dormir(Duration.ofSeconds(INTERVALO_S))) {
				return;
			}
		}
	}

	/** Uma volta dos realertas em cada cliente ativo. Devolve quantos saíram. */
	int realertarEmCadaCliente() {
		var enviados = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "realertas", cliente -> enviados.addAndGet(realertas.realertar()));
		return enviados.get();
	}

	private void rodarRealertas() {
		while (rodando) {
			try {
				realertarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha no laço de realertas", erro);
			}
			// A retomada (VR) roda junto, a cada 60 s, com o seu próprio tratamento: a falha de uma não pula a outra; desligada pela chave, não faz nada
			try {
				retomada.voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha no laço da retomada", erro);
			}
			if (!dormir(Duration.ofSeconds(Realertas.INTERVALO_S))) {
				return;
			}
		}
	}

	/** False se o desligamento interrompeu a espera. */
	private boolean dormir(Duration tempo) {
		try {
			Thread.sleep(tempo);
			return rodando;
		}
		catch (InterruptedException interrompido) {
			return false;
		}
	}

	/**
	 * O desligamento: os pedidos em curso viram "interrompido" e a conversa volta a ser agendada. A tarefa que já
	 * está enviando ao cliente tem até a espera configurada (o prazo do sendText) para terminar; cancelada no meio, o pedido não é
	 * refeito. O batimento é gravado no fim.
	 */
	public void encerrar() {
		List<Thread> tarefas = memoria.tarefas();
		var enviando = new ArrayList<Thread>();
		for (Thread t : tarefas) {
			if (memoria.enviando(t)) {
				enviando.add(t);
			}
			else {
				t.interrupt();
			}
		}
		try {
			if (!enviando.isEmpty()) {
				long limite = monotonico.nanos() + esperaNoDesligamento.toNanos();
				for (Thread t : enviando) {
					long resto = limite - monotonico.nanos();
					if (resto > 0) {
						t.join(Duration.ofNanos(resto));
					}
				}
				for (Thread t : enviando) {
					if (t.isAlive()) {
						log.warn("Atendimento: envio ao cliente ainda em curso no desligamento: cancelado (não será refeito)");
						t.interrupt();
					}
				}
			}
			for (Thread t : tarefas) {
				t.join(Duration.ofSeconds(30));
			}
		}
		catch (InterruptedException interrompido) {
			// O próprio desligamento cancelado: as tarefas seguem e o batimento não é gravado
			Thread.currentThread().interrupt();
			return;
		}
		// Desligamento limpo: vivo até aqui (a próxima subida mede a queda a partir deste momento)
		try {
			bater(null);
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao gravar o batimento no desligamento", erro);
		}
	}

	@Override
	public void stop(Runnable callback) {
		pararLacos();
		Thread.ofPlatform().name("desligamento-do-agendador").start(() -> {
			try {
				stop();
			}
			finally {
				callback.run();
			}
		});
	}

	private void pararLacos() {
		rodando = false;
		for (Thread t : new Thread[]{laco, lacoDeRealertas}) {
			if (t != null) {
				t.interrupt();
			}
		}
	}

	@Override
	public synchronized void stop() {
		pararLacos();
		for (Thread t : new Thread[]{laco, lacoDeRealertas}) {
			try {
				if (t != null) {
					t.join(Duration.ofSeconds(5));
				}
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
		laco = null;
		lacoDeRealertas = null;
		encerrar();
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		// Menor que a do servidor web (MAX-2048): a recuperação do start() termina antes da primeira requisição. No desligamento, o web server (e os outros laços) param antes; o stop(Runnable) segue
		// em paralelo e o contexto espera o callback.
		return Integer.MAX_VALUE - 2100;
	}
}
