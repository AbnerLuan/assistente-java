package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.CompromissoMudou;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.Entrada;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.FiltroDaOferta;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.Oferta;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Vaga;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O laço da lista de espera (AG6, DG6.2 a DG6.4): a cada 60 s (e quando um compromisso é cancelado, remarcado ou vence, depois do commit), em cada cliente ativo com o portão aberto e a agenda
 * ativa com lista de espera, põe em ordem as entradas ({@link ListaDeEspera#reconciliar}, validade) e processa as vagas da fila: a primeira entrada da ordem de chegada que serve recebe a oferta (o
 * pendente que segura o horário) e a mensagem sai pelos freios da agenda (janela, teto, espaçamento do número, lock da conversa). Só se cria a oferta quando o envio pode sair agora: horário
 * nunca fica seguro com mensagem parada. A fila fica no banco: a queda no meio deixa a vaga para a volta seguinte. Só sobe com a chave geral da agenda e as tarefas de fundo do atendimento
 * ligadas (os testes as desligam e chamam {@link #voltarEmCadaCliente}). A thread nunca morre por exceção; o desligamento a interrompe e espera até 5 s.
 */
@Component
@EnableConfigurationProperties(PropriedadesDasTarefasDoAtendimento.class)
@NoPerfilAtendimento
public class LacoDaListaDeEspera implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDaListaDeEspera.class);
	static final Duration INTERVALO = Duration.ofSeconds(60);
	/** Depois disto uma reserva ainda {@code reservada} é de um processo que caiu (o envio espera o lock por até 30 s). */
	private static final Duration RESERVA_VELHA = Duration.ofMinutes(2);
	/** Quantas vagas uma volta processa. */
	private static final int VAGAS_POR_VOLTA = 50;
	/** Quantas ofertas uma vaga rende numa volta (os freios do número já limitam a uma por vez; outro número pode seguir). */
	private static final int OFERTAS_POR_VAGA = 5;
	/** Os eventos que abrem horário: o laço acorda na hora, sem esperar os 60 s. */
	private static final Set<String> ABREM_HORARIO = Set.of("cancelado", "remarcado", "expirado");
	private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

	private final PercursoDosClientes percurso;
	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final ListaDeEspera espera;
	private final EnvioDaOferta envioDaOferta;
	private final FreiosDaAgenda freios;
	private final ElegibilidadeDoContato contato;
	private final NumerosDoAgendador numeros;
	private final JdbcClient jdbc;
	private final Clock relogio;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	LacoDaListaDeEspera(PercursoDosClientes percurso, PortaoDaAgenda portao, ConsultasDaAgenda consultas, ListaDeEspera espera, EnvioDaOferta envioDaOferta,
			FreiosDaAgenda freios, ElegibilidadeDoContato contato, NumerosDoAgendador numeros, JdbcClient jdbc, Clock relogio,
			PropriedadesDasTarefasDoAtendimento tarefas) {
		this.percurso = percurso;
		this.portao = portao;
		this.consultas = consultas;
		this.espera = espera;
		this.envioDaOferta = envioDaOferta;
		this.freios = freios;
		this.contato = contato;
		this.numeros = numeros;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.tarefasDeFundo = tarefas.tarefasDeFundo();
	}

	// --- o que o ciclo de vida e os testes chamam ---

	/** Uma volta em cada cliente ativo com a agenda ligada; devolve quantas ofertas fez. */
	public int voltarEmCadaCliente() {
		var ofertas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: lista de espera", cliente -> ofertas.addAndGet(voltar()));
		return ofertas.get();
	}

	/** Na subida, antes da primeira volta: a reserva da oferta que ficou {@code reservada} vira {@code incerta} (ninguém está enviando ainda), em cada cliente ativo: nunca se reenvia. */
	public int recuperarNaSubida() {
		var incertas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: recuperação das ofertas da lista de espera", cliente -> {
			if (!portao.valeParaCliente()) {
				return;
			}
			int n = espera.marcarEnviosIncertos(null);
			if (n > 0) {
				log.warn("Agenda: {} oferta(s) da lista de espera interrompida(s) pela queda ficam como incertas e nunca serão reenviadas", n);
			}
			incertas.addAndGet(n);
		});
		return incertas.get();
	}

	/** O compromisso que abre horário acorda o laço, numa thread à parte (nunca sob o lock de quem gravou). Parado (os testes), não faz nada. */
	@EventListener
	void aoMudar(CompromissoMudou mudou) {
		if (!rodando || !ABREM_HORARIO.contains(mudou.tipo())) {
			return;
		}
		try {
			EXECUTOR.execute(ContextoDoCliente.propagar(() -> {
				try {
					voltar();
				}
				catch (CancellationException parando) {
					throw parando;
				}
				catch (RuntimeException falha) {
					log.error("Agenda: falha na volta da lista de espera acordada pelo compromisso {} ({})", mudou.compromissoId(),
							falha.getClass().getSimpleName());
				}
			}));
		}
		catch (RuntimeException falha) {
			// a volta dos 60 s pega a vaga
			log.error("Agenda: volta da lista de espera não despachada ({})", falha.getClass().getSimpleName());
		}
	}

	// --- uma volta, no cliente do contexto ---

	/** Uma volta no cliente do contexto. */
	int voltar() {
		if (!portao.valeParaCliente()) {
			return 0;
		}
		Agenda agenda;
		try {
			agenda = consultas.agenda();
		}
		catch (ErroDaAgenda semAgenda) {
			return 0;
		}
		if (!agenda.listaDeEspera()) {
			// lista desligada: as vagas que sobraram não serão ofertadas; ficam processadas para a retenção limpar
			espera.descartarVagas(relogio.instant());
			return 0;
		}
		if (!agenda.ativa()) {
			return 0;
		}
		Instant agora = relogio.instant();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		// a reserva que ficou "reservada" há mais que o envio leva (queda no meio) vira incerta e nunca é reenviada
		espera.marcarEnviosIncertos(agora.minus(RESERVA_VELHA));
		espera.reconciliar(agora);
		espera.vencerEntradas(agora.atZone(fuso).toLocalDate());
		var vezes = new java.util.HashMap<Long, Vez>();
		var filtro = filtroDosFreios(fuso, agora, vezes);
		int ofertas = 0;
		for (Vaga vaga : espera.vagasPendentes(VAGAS_POR_VOLTA)) {
			try {
				ofertas += processar(vaga, vezes, filtro, agora);
			}
			catch (CancellationException parando) {
				throw parando;
			}
			catch (RuntimeException erro) {
				// a falha de uma vaga não para as outras; nenhum dado de contato vai para o log
				log.error("Agenda: falha na vaga {} da lista de espera ({})", vaga.id(), erro.getClass().getSimpleName());
			}
		}
		return ofertas;
	}

	/** A vez de um número reivindicada para uma entrada (AG5): {@code proximo} é o espaçamento marcado, devolvido se nada sair. */
	private record Vez(long numeroId, Instant proximo) {
	}

	private int processar(Vaga vaga, Map<Long, Vez> vezes, FiltroDaOferta filtro, Instant agora) {
		int ofertas = 0;
		for (int i = 0; i < OFERTAS_POR_VAGA; i++) {
			Optional<Oferta> oferta;
			try {
				oferta = espera.ofertar(vaga.id(), agora, filtro).oferta();
			}
			catch (RuntimeException | Error falha) {
				devolverTodas(vezes);
				throw falha;
			}
			// as vezes reivindicadas para números que não receberam a oferta voltam a eles
			Conversa daConversa = oferta.isPresent() ? conversa(oferta.get().conversaId()) : null;
			Vez daOferta = daConversa == null ? null : vezes.remove(daConversa.numeroId());
			devolverTodas(vezes);
			if (oferta.isEmpty()) {
				break;
			}
			ofertas++;
			enviar(oferta.get(), daOferta);
		}
		return ofertas;
	}

	private void devolverTodas(Map<Long, Vez> vezes) {
		vezes.values().forEach(v -> freios.devolverAVez(v.numeroId(), v.proximo()));
		vezes.clear();
	}

	private record Conversa(long numeroId, String jid, String tipoJid) {
	}

	private @Nullable Conversa conversa(long conversaId) {
		return jdbc.sql("SELECT numero_id, jid, tipo_jid FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Conversa(rs.getLong("numero_id"), rs.getString("jid"), rs.getString("tipo_jid"))).optional().orElse(null);
	}

	private void enviar(Oferta oferta, @Nullable Vez vez) {
		String desfecho = null;
		try {
			Conversa c = conversa(oferta.conversaId());
			if (c == null) {
				espera.desfazerOferta(oferta);
				return;
			}
			desfecho = envioDaOferta.enviar(oferta, c.numeroId(), c.jid());
		}
		finally {
			// Nada foi ao POST (nem por exceção): o número não espera um espaçamento que não houve. O que foi ao POST já gravou o desfecho no ritmo do número (EnvioDaOferta)
			boolean foiAoPost = EnvioDaOferta.ENVIADA.equals(desfecho) || EnvioDaOferta.FALHOU.equals(desfecho) || EnvioDaOferta.INCERTA.equals(desfecho);
			if (vez != null && !foiAoPost) {
				freios.devolverAVez(vez.numeroId(), vez.proximo());
			}
		}
	}

	/**
	 * Quem pode receber a oferta agora (DG6.3 e DG6.4): conversa individual de um número com a agenda ligada, contato que não é bloqueado, ignorado nem "sem interesse" (pula) e os freios do
	 * número (janela, pausa por falhas, espaçamento, teto: espera, para a oferta nunca segurar horário com mensagem parada).
	 */
	private FiltroDaOferta filtroDosFreios(ZoneId fuso, Instant agora, Map<Long, Vez> vezes) {
		return (Entrada e) -> {
			Conversa c = conversa(e.conversaId());
			if (c == null || !"individual".equals(c.tipoJid()) || portao.valeParaNumero(c.numeroId()).isEmpty()) {
				return FiltroDaOferta.Decisao.PULAR;
			}
			if (contato.motivoDaConversa(c.numeroId(), e.conversaId(), c.jid()).isPresent()) {
				return FiltroDaOferta.Decisao.PULAR;
			}
			// a vez deste número já é desta volta (uma entrada anterior a reivindicou e não ficou com a vaga): vale para as outras entradas dele
			if (vezes.containsKey(c.numeroId())) {
				return FiltroDaOferta.Decisao.PODE;
			}
			// número parado é temporário (a vez volta quando ele volta); janela, pausa e espaçamento adiam
			if (numeros.parado(c.numeroId()) || !freios.dentroDaJanela(agora, fuso) || freios.pausado(c.numeroId(), agora)
					|| freios.esperandoOEspacamento(c.numeroId(), agora)) {
				return FiltroDaOferta.Decisao.ESPERAR;
			}
			// A vez do número é reivindicada no banco, como no laço da confirmação: dos laços que chegam juntos (confirmação, lembrete, oferta) um só passa; o teto é lido já com a vez na mão
			Instant proximo = freios.reivindicarAVez(c.numeroId(), agora);
			if (proximo == null) {
				return FiltroDaOferta.Decisao.ESPERAR;
			}
			if (freios.tetoAtingido(agora, fuso, c.numeroId())) {
				freios.devolverAVez(c.numeroId(), proximo);
				return FiltroDaOferta.Decisao.ESPERAR;
			}
			vezes.put(c.numeroId(), new Vez(c.numeroId(), proximo));
			return FiltroDaOferta.Decisao.PODE;
		};
	}

	// --- o ciclo de vida ---

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !portao.chaveLigada() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-da-lista-de-espera-da-agenda").start(ContextoDoCliente.propagar(this::rodar));
	}

	private void rodar() {
		try {
			recuperarNaSubida();
		}
		catch (CancellationException parando) {
			return;
		}
		catch (RuntimeException erro) {
			log.error("Agenda: falha ao recuperar as ofertas interrompidas", PercursoDosClientes.semMensagem(erro));
		}
		while (rodando) {
			try {
				voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Agenda: falha no laço da lista de espera", PercursoDosClientes.semMensagem(erro));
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
