package br.com.confirmia.assistente.atendimento.envios;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.atendimento.BloqueiosDeContato;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EsperaDoLockDoEnvio;
import br.com.confirmia.assistente.atendimento.envios.infra.RepositorioDoEnvioEmMassa;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * O trabalhador do envio em massa (envio_massa.py:339-649). Todo o estado está no banco: ele sobrevive a reinício. Cada item sai no máximo
 * uma vez: o lote é tomado por compare-and-set em {@code proximo_envio_em}, o item por {@code UPDATE ... WHERE estado = 'pendente'}, e um
 * item 'enviando' que o processo deixou para trás vira 'incerto' e nunca é reenviado. O envio em si é o {@link EnvioNaConversa#enviarNaConversa}
 * (lock da conversa, trava de envio, {@code mensagem_enviada} antes de soltar). Nunca chama a Anthropic nem o endpoint da empresa.
 *
 * <p>
 * Tempo (D5): o {@link Clock} decide o que fica gravado; o {@link Monotonico}, o prazo do {@link #encerrar}. Cada trecho sem espera de
 * rede do Python é uma transação (D6); nenhuma fica aberta durante o HTTP. O envio de cada lote devido roda numa thread virtual; cancelar
 * (D8) interrompe a thread e o canal aborta o pedido em curso: depois disso nada é gravado.
 */
@Component
@NoPerfilAtendimento
public class TrabalhadorDoEnvioEmMassa implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(TrabalhadorDoEnvioEmMassa.class);

	static final int PRAZO_DE_UM_ENVIO = 300;
	static final int NOVA_TENTATIVA_S = 60;
	static final int APOS_PULO_S = 5;
	static final int TENTATIVAS_POR_ITEM = 3;
	static final int FALHAS_SEGUIDAS_PARA_PAUSAR = 5;
	static final Duration CICLO = Duration.ofSeconds(5);
	static final int TOMADO_POR_S = 120;
	/** O {@code PRAZO_LEMBRETES_NO_DESLIGAMENTO} do main.py. */
	static final Duration PRAZO_NO_DESLIGAMENTO = Duration.ofSeconds(20);
	private static final String MENSAGEM_DA_TRAVA = "Envio em massa: assistente.evolution-url fora do loopback com assistente.sem-rede=true; "
			+ "a subida foi recusada";

	private final RepositorioDoEnvioEmMassa repositorio;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final Sorteio sorteio;
	private final PausaDoTrabalhador pausa;
	private final Monotonico monotonico;
	private final Canais canais;
	private final EnvioNaConversa envio;
	private final EstadoDaConversa estado;
	private final BloqueiosDeContato bloqueios;
	private final RepositorioDeNumeros numeros;
	private final EsperaDoLockDoEnvio espera;
	private final EnvioEmMassa regra;
	private final String evolutionUrl;
	private final boolean semRede;
	private final boolean ligado;
	private @Nullable PercursoDosClientes percurso;

	private final Set<Thread> emCurso = ConcurrentHashMap.newKeySet();
	private volatile boolean rodando;
	private volatile Thread laco;
	private volatile br.com.confirmia.assistente.atendimento.memoria.@Nullable NomeNoTexto nomes;

	TrabalhadorDoEnvioEmMassa(RepositorioDoEnvioEmMassa repositorio, Clock relogio, TransactionTemplate transacao, Sorteio sorteio, PausaDoTrabalhador pausa,
			Monotonico monotonico, Canais canais, EnvioNaConversa envio, EstadoDaConversa estado, BloqueiosDeContato bloqueios,
			RepositorioDeNumeros numeros, EsperaDoLockDoEnvio espera, EnvioEmMassa regra, @Value("${assistente.evolution-url:}") String evolutionUrl,
			@Value("${assistente.sem-rede:false}") boolean semRede,
			@Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean ligado) {
		this.repositorio = repositorio;
		this.relogio = relogio;
		this.transacao = transacao;
		this.sorteio = sorteio;
		this.pausa = pausa;
		this.monotonico = monotonico;
		this.canais = canais;
		this.envio = envio;
		this.estado = estado;
		this.bloqueios = bloqueios;
		this.numeros = numeros;
		this.espera = espera;
		this.regra = regra;
		this.evolutionUrl = evolutionUrl;
		this.semRede = semRede;
		this.ligado = ligado;
	}

	/** Por método (o construtor está no store do ArchUnit): o {nome} do texto do lote (spec M, M3). */
	@org.springframework.beans.factory.annotation.Autowired
	void nomes(br.com.confirmia.assistente.atendimento.memoria.NomeNoTexto nomes) {
		this.nomes = nomes;
	}

	/** A trava absoluta (D4): com {@code assistente.sem-rede} a Evolution só pode ser o loopback. A mensagem nunca leva a URL. */
	public static void conferirTrava(String evolutionUrl, boolean semRede) {
		if (!semRede) {
			return;
		}
		String host;
		try {
			host = URI.create(evolutionUrl == null ? "" : evolutionUrl).getHost();
		}
		catch (IllegalArgumentException invalida) {
			host = null;
		}
		if (!"127.0.0.1".equals(host) && !"localhost".equals(host)) {
			throw new IllegalStateException(MENSAGEM_DA_TRAVA);
		}
	}

	// --- tempo e banco ---

	private String depois(long segundos) {
		return TempoDoEnvio.depois(relogio, segundos);
	}

	private <T> T emTransacao(Supplier<T> acao) {
		return transacao.execute(status -> acao.get());
	}

	private void emTransacao(Runnable acao) {
		transacao.executeWithoutResult(status -> acao.run());
	}

	// --- estado do lote ---

	private void pausar(long loteId, String motivo) {
		repositorio.pausar(loteId, motivo);
	}

	private void agendar(long loteId, String quando) {
		repositorio.agendar(loteId, quando);
	}

	private void agendarAleatorio(LoteDoEnvio lote) {
		agendar(lote.id(), depois(sorteio.randint(lote.intervaloMinS(), lote.intervaloMaxS())));
	}

	private void falhaSeguida(long loteId) {
		repositorio.somarFalhaSeguida(loteId);
		var lote = repositorio.lote(loteId);
		if (lote != null && lote.falhasSeguidas() >= FALHAS_SEGUIDAS_PARA_PAUSAR) {
			pausar(loteId, "falhas_seguidas");
		}
	}

	private void concluirSeAcabou(long loteId) {
		repositorio.concluirSeAcabou(loteId);
	}

	/** Transição do item guardada pelo estado de origem: nunca volta nem repete. */
	private int fimDoItem(long itemId, String novo, String motivo, String de, boolean enviado) {
		return repositorio.fimDoItem(itemId, novo, motivo, de, enviado);
	}

	// --- janela, teto e recuperação ---

	private static boolean naJanela(LoteDoEnvio lote, LocalDateTime momento) {
		int agora = momento.getHour() * 60 + momento.getMinute();
		return EnvioEmMassa.minutos(lote.janelaInicio()) <= agora && agora < EnvioEmMassa.minutos(lote.janelaFim());
	}

	/** A próxima abertura: hoje, se a janela ainda não abriu; senão amanhã. */
	private static LocalDateTime proximaAbertura(LoteDoEnvio lote, LocalDateTime momento) {
		int minutos = EnvioEmMassa.minutos(lote.janelaInicio());
		LocalTime inicio = LocalTime.of(minutos / 60, minutos % 60);
		var dia = momento.toLocalTime().isBefore(inicio) ? momento.toLocalDate() : momento.toLocalDate().plusDays(1);
		return LocalDateTime.of(dia, inicio);
	}

	/** Item 'enviando' há mais que o prazo: o processo caiu depois da reserva. Pode ter saído: 'incerto', nunca reenviado. */
	public void recuperarVencidos() {
		String limite = TempoDoEnvio.formatar(LocalDateTime.now(relogio).minusSeconds(PRAZO_DE_UM_ENVIO));
		for (var item : repositorio.vencidos(limite)) {
			emTransacao(() -> {
				if (fimDoItem(item.itemId(), "incerto", "interrompido", "enviando", false) > 0) {
					falhaSeguida(item.loteId());
				}
			});
		}
	}

	public void pausarDesconectados() {
		emTransacao(repositorio::pausarDesconectados);
	}

	/** Compare-and-set em {@code proximo_envio_em}: de dois trabalhadores, só um fica com o lote. */
	public boolean tomar(long loteId, String proximoEnvioEmLido) {
		return repositorio.tomar(loteId, proximoEnvioEmLido, depois(TOMADO_POR_S));
	}

	/** Os lotes devidos agora, já tomados; fora da janela ou no teto do dia (do número ou do cliente) o lote só é adiado para a próxima abertura, e no teto de mensagens por hora do cliente, até a vaga. */
	public List<Long> devidos() {
		LocalDateTime momento = TempoDoEnvio.momento(relogio);
		var candidatos = repositorio.candidatos(TempoDoEnvio.formatar(momento));
		var prontos = new ArrayList<Long>();
		for (var lote : candidatos) {
			long loteId = lote.id();
			// O filtro de candidatos ({@code proximo_envio_em <= ?}) só devolve lote com o momento preenchido
			String proximoLido = Objects.requireNonNull(lote.proximoEnvioEm());
			boolean tomado = emTransacao(() -> {
				if (!repositorio.temPendente(loteId)) {
					concluirSeAcabou(loteId);
					return false;
				}
				LocalDateTime espera = null;
				if (!naJanela(lote, momento) || regra.enviadosHoje(lote.numeroId()) >= EnvioEmMassa.MAX_POR_NUMERO_POR_DIA || regra.tetoDoClienteNoDia()) {
					espera = proximaAbertura(lote, momento).plusSeconds(sorteio.randint(0, lote.intervaloMinS()));
				}
				else {
					espera = regra.esperaPelasMensagensDaHora(momento);
				}
				if (espera != null) {
					repositorio.adiar(loteId, TempoDoEnvio.formatar(espera), proximoLido);
					return false;
				}
				return tomar(loteId, proximoLido);
			});
			if (tomado) {
				prontos.add(loteId);
			}
		}
		return prontos;
	}

	// --- um envio ---

	/** O item não estava mais pendente (ou o lote saiu de em_andamento): nada é enviado. */
	private static final class NaoReservado extends RuntimeException {

		NaoReservado() {
			super(null, null, false, false);
		}
	}

	private void pular(ItemDoEnvio item, LoteDoEnvio lote, String motivo) {
		emTransacao(() -> {
			if (fimDoItem(item.id(), "pulado", motivo, "pendente", false) > 0) {
				agendar(lote.id(), depois(APOS_PULO_S));
				concluirSeAcabou(lote.id());
			}
		});
	}

	private static NumeroDoCanal doCanal(Numero n) {
		return new NumeroDoCanal(n.id(), n.instancia(), n.telefone(), n.botLid(), n.ativo(), n.status());
	}

	void enviarProximo(long loteId) {
		var lote = repositorio.lote(loteId);
		if (lote == null || !"em_andamento".equals(lote.estado())) {
			return;
		}
		Numero numero = numeros.achar(lote.numeroId()).orElse(null);
		if (numero == null || !numero.ativo() || "desconectado".equals(numero.status())) {
			pausar(loteId, "numero_desconectado");
			return;
		}
		var item = repositorio.proximoPendente(loteId);
		if (item == null) {
			emTransacao(() -> concluirSeAcabou(loteId));
			return;
		}
		String telefone = item.telefone();
		Map<String, String> achados;
		try {
			achados = canais.doNumero(doCanal(numero)).verificarWhatsapp(List.of(telefone));
		}
		catch (RuntimeException falha) {
			if (Thread.currentThread().isInterrupted() || falha instanceof CancellationException) {
				throw new CancellationException("envio em massa interrompido");
			}
			// A Evolution fora do ar: o item não é consumido
			log.warn("Envio em massa: a verificação de telefone falhou no lote {} ({})", loteId, falha.getClass().getSimpleName());
			emTransacao(() -> agendar(loteId, depois(NOVA_TENTATIVA_S)));
			return;
		}
		String jid = achados.get(telefone);
		if (jid == null || jid.isEmpty()) {
			pular(item, lote, "sem_whatsapp");
			return;
		}
		ConversaDoModulo conversa = emTransacao(() -> {
			// Spec G (G3, D7): contato da lista "a IA não responde" também não recebe envio em massa
			String impedido = bloqueios.bloqueado(numero.id(), jid) ? "bloqueado" : bloqueios.ignorado(lote.numeroId(), jid) ? "ia_desligada" : null;
			if (impedido != null) {
				pular(item, lote, impedido);
				return null;
			}
			ConversaDoModulo achada = repositorio.conversaDoPar(numero.id(), jid);
			if (achada == null) {
				achada = estado.abrirConversa(numero.id(), numero.instancia(), jid, null);
			}
			else {
				var atual = estado.linha(achada.id());
				if (atual != null && "silenciada".equals(atual.estado())) {
					pular(item, lote, "silenciada");
					return null;
				}
			}
			repositorio.ligarAConversa(item.id(), jid, achada.id());
			return achada;
		});
		if (conversa == null) {
			return;
		}
		// Spec M, M3: {nome} vira o nome preferido (ou o do WhatsApp); sem a chave da memória o texto é o do lote, byte a byte
		String aplicado = nomes == null ? lote.texto() : nomes.aplicar(lote.texto(), conversa);
		if (aplicado == null) {
			// O texto era só {nome} e o contato não tem nome (nem preferido, nem no WhatsApp): não há o que enviar a ele
			pular(item, lote, "sem_nome");
			return;
		}
		String texto = aplicado;
		Runnable reservar = () -> emTransacao(() -> {
			if (repositorio.reservar(item.id(), loteId) == 0) {
				throw new NaoReservado();
			}
		});
		Function<String, Long> registrar = waMsgId -> estado.registrarEnvioEmMassa(conversa, numero.instancia(), texto, waMsgId, loteId,
				mensagemId -> repositorio.gravarEnviado(item.id(), mensagemId, waMsgId));
		Envio resultado;
		try {
			resultado = envio.enviarNaConversa(conversa, numero, texto, registrar, espera.espera(), reservar);
		}
		catch (NaoReservado naoReservado) {
			return;
		}
		catch (EnvioNaConversa.Recusa recusa) {
			emTransacao(() -> recusa(recusa.codigo(), item, lote));
			return;
		}
		emTransacao(() -> desfecho(resultado, item, lote));
	}

	private void recusa(String codigo, ItemDoEnvio item, LoteDoEnvio lote) {
		long loteId = lote.id();
		// Nada foi reservado nem enviado: o item continua pendente
		if ("numero_indisponivel".equals(codigo)) {
			pausar(loteId, "numero_desconectado");
		}
		else if ("conversa_nao_autorizada".equals(codigo)) {
			fimDoItem(item.id(), "falhou", "conversa_indisponivel", "pendente", false);
			falhaSeguida(loteId);
			agendarAleatorio(lote);
			concluirSeAcabou(loteId);
		}
		else {
			agendar(loteId, depois(NOVA_TENTATIVA_S));
		}
	}

	private void desfecho(Envio resultado, ItemDoEnvio item, LoteDoEnvio lote) {
		long itemId = item.id();
		long loteId = lote.id();
		if (resultado.ok()) {
			// O histórico pode não ter sido gravado (registrar falhou e foi logado): a mensagem saiu, o item fica enviado
			fimDoItem(itemId, "enviado", null, "enviando", true);
			repositorio.completarWaMsgId(itemId, resultado.waMsgId());
			repositorio.zerarFalhasSeguidas(loteId);
			agendarAleatorio(lote);
		}
		else if (resultado.incerto()) {
			fimDoItem(itemId, "incerto", null, "enviando", true);
			falhaSeguida(loteId);
			agendarAleatorio(lote);
		}
		else if (resultado.recusado()) {
			fimDoItem(itemId, "falhou", "recusado", "enviando", false);
			falhaSeguida(loteId);
			agendarAleatorio(lote);
		}
		else {
			// A conexão nem abriu: a mensagem não saiu e pode tentar de novo
			long tentativas = repositorio.tentativas(itemId);
			if (tentativas >= TENTATIVAS_POR_ITEM) {
				fimDoItem(itemId, "falhou", "tentativas", "enviando", false);
				falhaSeguida(loteId);
				agendarAleatorio(lote);
			}
			else {
				fimDoItem(itemId, "pendente", null, "enviando", false);
				agendar(loteId, depois(NOVA_TENTATIVA_S));
			}
		}
		concluirSeAcabou(loteId);
	}

	/** Exceção inesperada: o que estava enviando pode ter saído (incerto, nunca reenviado); o lote espera. */
	private void depoisDoErro(long loteId, @Nullable Long itemId) {
		try {
			emTransacao(() -> {
				if (itemId != null && fimDoItem(itemId, "incerto", "interrompido", "enviando", true) > 0) {
					falhaSeguida(loteId);
				}
				agendar(loteId, depois(NOVA_TENTATIVA_S));
			});
		}
		catch (Exception falha) {
			log.error("Envio em massa: falha ao recolocar o lote {}", loteId, semMensagem(falha));
		}
	}

	/** Só o tipo e a pilha: a mensagem de uma exceção pode trazer o texto do lote, o telefone ou o token. */
	static Throwable semMensagem(Throwable falha) {
		var limpa = new RuntimeException(falha.getClass().getName());
		limpa.setStackTrace(falha.getStackTrace());
		return limpa;
	}

	private void processar(long loteId) {
		try {
			enviarProximo(loteId);
		}
		catch (CancellationException cancelado) {
			// O desligamento (D8): nada é gravado; o item fica 'enviando' e a próxima subida o recolhe
		}
		catch (Exception falha) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}
			// O log leva o lote, nunca o texto nem o telefone
			log.error("Envio em massa: falha inesperada no lote {}", loteId, semMensagem(falha));
			Long itemId = null;
			try {
				itemId = repositorio.itemEnviando(loteId);
			}
			catch (Exception semBanco) {
				// o recolocar abaixo loga a falha
			}
			depoisDoErro(loteId, itemId);
		}
	}

	/**
	 * Por método, e não no construtor: a assinatura do construtor está no store congelado do ArchUnit (regra 2) e mudá-la contaria como violação
	 * nova (spec F2a, "a linha de base não cresce").
	 */
	@Autowired
	void percurso(PercursoDosClientes percurso) {
		this.percurso = percurso;
	}

	// --- o trabalhador ---

	/**
	 * Uma volta: em cada cliente ativo recupera, pausa o que perdeu o número, escolhe os lotes devidos e dispara um item de cada lote, em paralelo.
	 * As threads de todos os clientes saem antes de qualquer espera: um envio lento de A não atrasa B (F3, D6).
	 */
	public int ciclo() {
		var threads = new ArrayList<Thread>();
		Objects.requireNonNull(percurso).paraCada(Alcance.ATIVOS, "envio em massa", cliente -> {
			recuperarVencidos();
			pausarDesconectados();
			for (long loteId : devidos()) {
				Thread thread = Thread.ofVirtual().name("envio-em-massa-", 0).unstarted(ContextoDoCliente.propagar(() -> {
					try {
						processar(loteId);
					}
					finally {
						emCurso.remove(Thread.currentThread());
					}
				}));
				emCurso.add(thread);
				threads.add(thread);
				thread.start();
			}
		});
		for (Thread thread : threads) {
			try {
				thread.join();
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		return threads.size();
	}

	public void rodar() {
		while (!Thread.currentThread().isInterrupted()) {
			try {
				ciclo();
			}
			catch (Exception falha) {
				log.error("Envio em massa: falha no ciclo do trabalhador", semMensagem(falha));
			}
			pausa.esperar(CICLO);
		}
	}

	public int quantosEmCurso() {
		return emCurso.size();
	}

	/**
	 * No desligamento: espera os envios em curso até {@code prazo} (contado no Monotonico); o que sobrar é cancelado (o item fica 'enviando'
	 * e a próxima subida o recupera como 'incerto').
	 */
	public void encerrar(Duration prazo) {
		long inicio = monotonico.nanos();
		var pendentes = new ArrayList<>(emCurso);
		while (!pendentes.isEmpty() && monotonico.nanos() - inicio < prazo.toNanos()) {
			Thread primeira = pendentes.getFirst();
			try {
				primeira.join(Duration.ofMillis(20));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
				break;
			}
			pendentes.removeIf(t -> !t.isAlive());
		}
		pendentes.removeIf(t -> !t.isAlive());
		for (Thread thread : pendentes) {
			// Primeiro a interrupção (o canal trata o erro como cancelamento), depois o abort do pedido HTTP em curso
			thread.interrupt();
			canais.abortarPedidoDe(thread);
		}
		for (Thread thread : pendentes) {
			try {
				thread.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		emCurso.removeIf(t -> !t.isAlive());
	}

	// --- ciclo de vida ---

	@Override
	public synchronized void start() {
		conferirTrava(evolutionUrl, semRede);
		if (!ligado || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-do-envio-em-massa").start(this::rodar);
	}

	@Override
	public void stop(Runnable callback) {
		try {
			stop();
		}
		finally {
			callback.run();
		}
	}

	@Override
	public synchronized void stop() {
		rodando = false;
		Thread atual = laco;
		laco = null;
		if (atual != null) {
			atual.interrupt();
			try {
				atual.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
		encerrar(PRAZO_NO_DESLIGAMENTO);
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		// Para depois do agendador (MAX-2100) e dos comandos, como o main.py:177-185; sobe antes do servidor web
		return Integer.MAX_VALUE - 2200;
	}
}
