package br.com.confirmia.assistente.atendimento.envios;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.BloqueiosDeContato;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.painel.EnvioPeloPainel;
import br.com.confirmia.assistente.atendimento.painel.EsperaDoLockDoEnvio;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.nucleo.Monotonico;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * O trabalhador do envio em massa (envio_massa.py:339-649). Todo o estado está no banco: ele sobrevive a reinício. Cada item sai no máximo
 * uma vez: o lote é tomado por compare-and-set em {@code proximo_envio_em}, o item por {@code UPDATE ... WHERE estado = 'pendente'}, e um
 * item 'enviando' que o processo deixou para trás vira 'incerto' e nunca é reenviado. O envio em si é o {@link EnvioPeloPainel#enviarNaConversa}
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

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final Sorteio sorteio;
	private final PausaDoTrabalhador pausa;
	private final Monotonico monotonico;
	private final Canais canais;
	private final EnvioPeloPainel envio;
	private final EstadoDaConversa estado;
	private final BloqueiosDeContato bloqueios;
	private final RepositorioDeNumeros numeros;
	private final EsperaDoLockDoEnvio espera;
	private final EnvioEmMassa regra;
	private final String evolutionUrl;
	private final boolean semRede;
	private final boolean ligado;

	private final Set<Thread> emCurso = ConcurrentHashMap.newKeySet();
	private volatile boolean rodando;
	private volatile Thread laco;

	TrabalhadorDoEnvioEmMassa(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao, Sorteio sorteio, PausaDoTrabalhador pausa,
			Monotonico monotonico, Canais canais, EnvioPeloPainel envio, EstadoDaConversa estado, BloqueiosDeContato bloqueios,
			RepositorioDeNumeros numeros, EsperaDoLockDoEnvio espera, EnvioEmMassa regra, @Value("${assistente.evolution-url:}") String evolutionUrl,
			@Value("${assistente.sem-rede:false}") boolean semRede,
			@Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean ligado) {
		this.jdbc = jdbc;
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

	private String agora() {
		return TempoDoEnvio.agora(relogio);
	}

	private String depois(long segundos) {
		return TempoDoEnvio.depois(relogio, segundos);
	}

	private <T> T emTransacao(Supplier<T> acao) {
		return transacao.execute(status -> acao.get());
	}

	private void emTransacao(Runnable acao) {
		transacao.executeWithoutResult(status -> acao.run());
	}

	private Map<String, Object> lote(long loteId) {
		return jdbc.sql("SELECT * FROM atendimento_envio_lote WHERE id = ?").param(loteId).query().listOfRows().stream().findFirst()
			.orElse(null);
	}

	private static long l(Object valor) {
		return ((Number) valor).longValue();
	}

	// --- estado do lote ---

	private void pausar(long loteId, String motivo) {
		jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'pausado', pausa_motivo = ?, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento'").params(motivo, agora(), loteId).update();
	}

	private void agendar(long loteId, String quando) {
		jdbc.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ?, atualizado_em = ? WHERE id = ? AND estado = 'em_andamento'")
			.params(quando, agora(), loteId).update();
	}

	private void agendarAleatorio(Map<String, Object> lote) {
		agendar(l(lote.get("id")),
				depois(sorteio.randint((int) l(lote.get("intervalo_min_s")), (int) l(lote.get("intervalo_max_s")))));
	}

	private void falhaSeguida(long loteId) {
		jdbc.sql("UPDATE atendimento_envio_lote SET falhas_seguidas = falhas_seguidas + 1 WHERE id = ?").param(loteId).update();
		var lote = lote(loteId);
		if (lote != null && l(lote.get("falhas_seguidas")) >= FALHAS_SEGUIDAS_PARA_PAUSAR) {
			pausar(loteId, "falhas_seguidas");
		}
	}

	private void concluirSeAcabou(long loteId) {
		String momento = agora();
		jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'concluido', encerrado_em = ?, proximo_envio_em = NULL, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento' AND NOT EXISTS (SELECT 1 FROM atendimento_envio_item WHERE lote_id = ? "
				+ "AND estado IN ('pendente','enviando'))").params(momento, momento, loteId, loteId).update();
	}

	/** Transição do item guardada pelo estado de origem: nunca volta nem repete. */
	private int fimDoItem(long itemId, String novo, String motivo, String de, boolean enviado) {
		String momento = agora();
		return jdbc.sql("UPDATE atendimento_envio_item SET estado = ?, motivo = ?, atualizado_em = ?, "
				+ "enviado_em = CASE WHEN ? THEN ? ELSE enviado_em END WHERE id = ? AND estado = ?")
			.params(novo, motivo, momento, enviado ? 1 : 0, momento, itemId, de).update();
	}

	// --- janela, teto e recuperação ---

	private static boolean naJanela(Map<String, Object> lote, LocalDateTime momento) {
		int agora = momento.getHour() * 60 + momento.getMinute();
		return EnvioEmMassa.minutos(lote.get("janela_inicio")) <= agora && agora < EnvioEmMassa.minutos(lote.get("janela_fim"));
	}

	/** A próxima abertura: hoje, se a janela ainda não abriu; senão amanhã. */
	private static LocalDateTime proximaAbertura(Map<String, Object> lote, LocalDateTime momento) {
		int minutos = EnvioEmMassa.minutos(lote.get("janela_inicio"));
		LocalTime inicio = LocalTime.of(minutos / 60, minutos % 60);
		var dia = momento.toLocalTime().isBefore(inicio) ? momento.toLocalDate() : momento.toLocalDate().plusDays(1);
		return LocalDateTime.of(dia, inicio);
	}

	/** Item 'enviando' há mais que o prazo: o processo caiu depois da reserva. Pode ter saído: 'incerto', nunca reenviado. */
	public void recuperarVencidos() {
		String limite = TempoDoEnvio.formatar(LocalDateTime.now(relogio).minusSeconds(PRAZO_DE_UM_ENVIO));
		var vencidos = jdbc.sql("SELECT id, lote_id FROM atendimento_envio_item WHERE estado = 'enviando' AND reservado_em < ?")
			.param(limite).query().listOfRows();
		for (var item : vencidos) {
			emTransacao(() -> {
				if (fimDoItem(l(item.get("id")), "incerto", "interrompido", "enviando", false) > 0) {
					falhaSeguida(l(item.get("lote_id")));
				}
			});
		}
	}

	public void pausarDesconectados() {
		emTransacao(() -> jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'pausado', pausa_motivo = 'numero_desconectado', "
				+ "atualizado_em = ? WHERE estado = 'em_andamento' AND numero_id IN "
				+ "(SELECT id FROM numero WHERE ativo = 0 OR status = 'desconectado')").param(agora()).update());
	}

	/** Compare-and-set em {@code proximo_envio_em}: de dois trabalhadores, só um fica com o lote. */
	public boolean tomar(long loteId, String proximoEnvioEmLido) {
		return jdbc.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ?, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento' AND proximo_envio_em = ?")
			.params(depois(TOMADO_POR_S), agora(), loteId, proximoEnvioEmLido).update() > 0;
	}

	/** Os lotes devidos agora, já tomados; fora da janela ou no teto do dia o lote só é adiado para a próxima abertura. */
	public List<Long> devidos() {
		LocalDateTime momento = TempoDoEnvio.momento(relogio);
		var candidatos = jdbc.sql("SELECT * FROM atendimento_envio_lote l WHERE estado = 'em_andamento' AND proximo_envio_em <= ? "
				+ "AND NOT EXISTS (SELECT 1 FROM atendimento_envio_item i WHERE i.lote_id = l.id AND i.estado = 'enviando') "
				+ "ORDER BY proximo_envio_em, id").param(TempoDoEnvio.formatar(momento)).query().listOfRows();
		var prontos = new ArrayList<Long>();
		for (var lote : candidatos) {
			long loteId = l(lote.get("id"));
			boolean tomado = emTransacao(() -> {
				if (jdbc.sql("SELECT 1 FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'pendente' LIMIT 1").param(loteId)
					.query().listOfRows().isEmpty()) {
					concluirSeAcabou(loteId);
					return false;
				}
				LocalDateTime espera = null;
				if (!naJanela(lote, momento) || regra.enviadosHoje(l(lote.get("numero_id"))) >= EnvioEmMassa.MAX_POR_NUMERO_POR_DIA) {
					espera = proximaAbertura(lote, momento)
						.plusSeconds(sorteio.randint(0, (int) l(lote.get("intervalo_min_s"))));
				}
				if (espera != null) {
					jdbc.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ?, atualizado_em = ? "
							+ "WHERE id = ? AND estado = 'em_andamento' AND proximo_envio_em = ?")
						.params(TempoDoEnvio.formatar(espera), agora(), loteId, lote.get("proximo_envio_em")).update();
					return false;
				}
				return tomar(loteId, (String) lote.get("proximo_envio_em"));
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

	private void pular(Map<String, Object> item, Map<String, Object> lote, String motivo) {
		emTransacao(() -> {
			if (fimDoItem(l(item.get("id")), "pulado", motivo, "pendente", false) > 0) {
				agendar(l(lote.get("id")), depois(APOS_PULO_S));
				concluirSeAcabou(l(lote.get("id")));
			}
		});
	}

	private static NumeroDoCanal doCanal(Numero n) {
		return new NumeroDoCanal(n.id(), n.instancia(), n.telefone(), n.botLid(), n.ativo(), n.status());
	}

	private ConversaDoModulo conversaDoPar(long numeroId, String jid) {
		var linhas = jdbc.sql("SELECT id, numero_id, jid, apelido, autorizada, destino_tipo, destino_modulo FROM conversa "
				+ "WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query().listOfRows();
		if (linhas.isEmpty()) {
			return null;
		}
		var c = linhas.getFirst();
		return new ConversaDoModulo(l(c.get("id")), l(c.get("numero_id")), (String) c.get("jid"), (String) c.get("apelido"),
				l(c.get("autorizada")) != 0, (String) c.get("destino_tipo"), (String) c.get("destino_modulo"));
	}

	void enviarProximo(long loteId) {
		var lote = lote(loteId);
		if (lote == null || !"em_andamento".equals(lote.get("estado"))) {
			return;
		}
		Numero numero = numeros.achar(l(lote.get("numero_id"))).orElse(null);
		if (numero == null || !numero.ativo() || "desconectado".equals(numero.status())) {
			pausar(loteId, "numero_desconectado");
			return;
		}
		var itens = jdbc.sql("SELECT * FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'pendente' ORDER BY ordem LIMIT 1")
			.param(loteId).query().listOfRows();
		if (itens.isEmpty()) {
			emTransacao(() -> concluirSeAcabou(loteId));
			return;
		}
		var item = itens.getFirst();
		String telefone = (String) item.get("telefone");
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
			if (bloqueios.bloqueado(numero.id(), jid)) {
				pular(item, lote, "bloqueado");
				return null;
			}
			ConversaDoModulo achada = conversaDoPar(numero.id(), jid);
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
			jdbc.sql("UPDATE atendimento_envio_item SET jid = ?, conversa_id = ?, atualizado_em = ? WHERE id = ? AND estado = 'pendente'")
				.params(jid, achada.id(), agora(), item.get("id")).update();
			return achada;
		});
		if (conversa == null) {
			return;
		}
		String texto = (String) lote.get("texto");
		Runnable reservar = () -> emTransacao(() -> {
			int reservado = jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviando', reservado_em = ?, tentativas = tentativas + 1, "
					+ "atualizado_em = ? WHERE id = ? AND estado = 'pendente' AND EXISTS "
					+ "(SELECT 1 FROM atendimento_envio_lote WHERE id = ? AND estado = 'em_andamento')")
				.params(agora(), agora(), item.get("id"), loteId).update();
			if (reservado == 0) {
				throw new NaoReservado();
			}
		});
		Function<String, Long> registrar = waMsgId -> estado.registrarEnvioEmMassa(conversa, numero.instancia(), texto, waMsgId, loteId,
				mensagemId -> jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviado', motivo = NULL, mensagem_id = ?, wa_msg_id = ?, "
						+ "enviado_em = ?, atualizado_em = ? WHERE id = ? AND estado = 'enviando'")
					.params(mensagemId, waMsgId, agora(), agora(), item.get("id")).update());
		Envio resultado;
		try {
			resultado = envio.enviarNaConversa(conversa, numero, texto, registrar, espera.espera(), reservar);
		}
		catch (NaoReservado naoReservado) {
			return;
		}
		catch (EnvioPeloPainel.Recusa recusa) {
			emTransacao(() -> recusa(recusa.codigo(), item, lote));
			return;
		}
		emTransacao(() -> desfecho(resultado, item, lote));
	}

	private void recusa(String codigo, Map<String, Object> item, Map<String, Object> lote) {
		long loteId = l(lote.get("id"));
		// Nada foi reservado nem enviado: o item continua pendente
		if ("numero_indisponivel".equals(codigo)) {
			pausar(loteId, "numero_desconectado");
		}
		else if ("conversa_nao_autorizada".equals(codigo)) {
			fimDoItem(l(item.get("id")), "falhou", "conversa_indisponivel", "pendente", false);
			falhaSeguida(loteId);
			agendarAleatorio(lote);
			concluirSeAcabou(loteId);
		}
		else {
			agendar(loteId, depois(NOVA_TENTATIVA_S));
		}
	}

	private void desfecho(Envio resultado, Map<String, Object> item, Map<String, Object> lote) {
		long itemId = l(item.get("id"));
		long loteId = l(lote.get("id"));
		if (resultado.ok()) {
			// O histórico pode não ter sido gravado (registrar falhou e foi logado): a mensagem saiu, o item fica enviado
			fimDoItem(itemId, "enviado", null, "enviando", true);
			jdbc.sql("UPDATE atendimento_envio_item SET wa_msg_id = coalesce(wa_msg_id, ?) WHERE id = ?").params(resultado.waMsgId(), itemId)
				.update();
			jdbc.sql("UPDATE atendimento_envio_lote SET falhas_seguidas = 0 WHERE id = ?").param(loteId).update();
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
			long tentativas = jdbc.sql("SELECT tentativas FROM atendimento_envio_item WHERE id = ?").param(itemId).query(Long.class)
				.single();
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
	private void depoisDoErro(long loteId, Long itemId) {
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
				itemId = jdbc.sql("SELECT id FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'enviando'").param(loteId)
					.query(Long.class).optional().orElse(null);
			}
			catch (Exception semBanco) {
				// o recolocar abaixo loga a falha
			}
			depoisDoErro(loteId, itemId);
		}
	}

	// --- o trabalhador ---

	/** Uma volta: recupera, pausa o que perdeu o número, escolhe os lotes devidos e processa um item de cada, em paralelo. */
	public int ciclo() {
		recuperarVencidos();
		pausarDesconectados();
		var threads = new ArrayList<Thread>();
		for (long loteId : devidos()) {
			Thread thread = Thread.ofVirtual().name("envio-em-massa-", 0).unstarted(() -> {
				try {
					processar(loteId);
				}
				finally {
					emCurso.remove(Thread.currentThread());
				}
			});
			emCurso.add(thread);
			threads.add(thread);
			thread.start();
		}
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
