package br.com.confirmia.assistente.agentes;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.ia.Espera;

/**
 * O disparo dos lembretes (agentes.disparar_lembrete, _disparar_em_tarefa, encerrar_lembretes e verificar_lembretes,
 * agentes.py:84-178), só no PESSOAL: no ATENDIMENTO a IA nunca inicia conversa, nem o laço existe. {@link #verificarUmaVez}
 * é um ciclo (os testes o chamam direto); o laço de 30 s e o desligamento (main.py:157-170) são o {@link SmartLifecycle}, ligado
 * pela chave {@code assistente.lembretes.tarefas-de-fundo}.
 *
 * <p>
 * Cada lembrete dispara numa thread própria: o lock preso de uma conversa não segura os das outras. A vaga do lock da conversa
 * é reservada na ordem dos vencidos (por disparar_em), como as tarefas do asyncio, e esperada pela thread do disparo.
 */
@Component
public class DisparoDeLembretes implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(DisparoDeLembretes.class);
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final DateTimeFormatter DIA_E_HORA = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm");
	/** Número desconectado ou inativo: o lembrete espera; passado este atraso, é cancelado. */
	private static final double DESISTIR_SEGUNDOS = 24 * 3600;
	private static final double ATRASO_COM_AVISO_SEGUNDOS = 5 * 60;
	private static final int PRAZO_DO_CICLO_S = 30;
	private static final int PRAZO_NO_DESLIGAMENTO_S = 20;

	private record Vencido(long id, long conversaId, String texto, String dispararEm, String jid, long numeroId) {
	}

	private record Disparo(Thread thread, CompletableFuture<Void> terminou) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final Perfil perfil;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final Canais canais;
	private final boolean ligadas;
	private final PercursoDosClientes percurso;
	// id do lembrete -> disparo: um ciclo novo não dispara de novo o que ainda espera o lock (ou o envio) do anterior
	private final Map<Long, Disparo> emAndamento = new ConcurrentHashMap<>();
	// Lembretes de número do outro perfil já avisados no log: o ciclo roda a cada 30 s
	private final Set<Long> deOutroPerfil = ConcurrentHashMap.newKeySet();
	private volatile Thread laco;
	private volatile boolean rodando;
	// Nome inteiro e depois do laço: a linha de base dos avisos cita a linha de 'laco' (acrescentar linha acima dela viraria aviso novo)
	private final br.com.confirmia.assistente.base.limites.PortaoDosLimites limites;

	DisparoDeLembretes(JdbcClient jdbc, Clock relogio, Perfil perfil, LocksDeConversa locks, TravasDeEnvio travas,
			Canais canais, @Value("${assistente.lembretes.tarefas-de-fundo:true}") boolean ligadas, PercursoDosClientes percurso,
			br.com.confirmia.assistente.base.limites.PortaoDosLimites limites) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.perfil = perfil;
		this.locks = locks;
		this.travas = travas;
		this.canais = canais;
		this.ligadas = ligadas;
		this.percurso = percurso;
		this.limites = limites;
	}

	// --- um ciclo ---

	/**
	 * Uma volta: dispara os vencidos de cada cliente ativo (cada um pelo número do seu cliente, F3 D3). Um cliente que falha não impede os
	 * outros (o {@link PercursoDosClientes} loga a falha com o id dele). Só lança o cancelamento do desligamento.
	 */
	public void verificarUmaVez() {
		if (perfil.atendimento()) {
			return;
		}
		percurso.paraCada(Alcance.ATIVOS, "lembretes", cliente -> verificarDoCliente());
	}

	/** Dispara os vencidos do cliente do contexto que ainda não estão em andamento e espera o ciclo até 30 s. */
	private void verificarDoCliente() {
		// Mensagens por hora do cliente no teto (F3b, D14): o lembrete é proativo e fica pendente para a volta seguinte (nunca é cancelado por isso)
		if (limites.proativoBloqueado()) {
			return;
		}
		LocalDateTime agora = LocalDateTime.now(relogio);
		var novos = new ArrayList<CompletableFuture<Void>>();
		for (Vencido lembrete : vencidos(agora)) {
			if (emAndamento.containsKey(lembrete.id())) {
				continue;
			}
			var disparo = iniciar(lembrete, agora);
			if (disparo != null) {
				novos.add(disparo);
			}
		}
		// Espera o ciclo terminar, mas não além do intervalo: o que ficar preso segue sozinho
		if (!novos.isEmpty()) {
			try {
				CompletableFuture.allOf(novos.toArray(CompletableFuture[]::new)).get(PRAZO_DO_CICLO_S, TimeUnit.SECONDS);
			}
			catch (TimeoutException preso) {
				// segue sozinho
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
			catch (ExecutionException impossivel) {
				log.error("Falha ao verificar lembretes", impossivel);
			}
		}
	}

	private List<Vencido> vencidos(LocalDateTime agora) {
		// Conversa desautorizada não recebe nada: o lembrete fica pendente até voltar a ser autorizada
		return jdbc.sql("SELECT l.id, l.conversa_id, l.texto, l.disparar_em, c.jid, c.numero_id "
				+ "FROM lembrete l JOIN conversa c ON c.id = l.conversa_id "
				+ "WHERE l.disparado_em IS NULL AND NOT l.cancelado AND l.disparar_em <= ? AND c.autorizada "
				+ "ORDER BY l.disparar_em, l.id")
				.param(agora.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS))
				.query((rs, i) -> new Vencido(rs.getLong("id"), rs.getLong("conversa_id"), rs.getString("texto"),
						rs.getString("disparar_em"), rs.getString("jid"), rs.getLong("numero_id")))
				.list();
	}

	/** A parte do disparo antes do lock, na ordem dos vencidos; devolve o futuro da thread que espera a vez, ou null. */
	private CompletableFuture<Void> iniciar(Vencido lembrete, LocalDateTime agora) {
		try {
			LocalDateTime momento = lerMomento(lembrete.dispararEm());
			NumeroDoCanal numero = jdbc.sql("SELECT id, instancia, telefone, bot_lid, ativo, status FROM numero WHERE id = ?")
					.param(lembrete.numeroId())
					.query((rs, i) -> new NumeroDoCanal(rs.getLong("id"), rs.getString("instancia"), rs.getString("telefone"),
							rs.getString("bot_lid"), rs.getBoolean("ativo"), rs.getString("status")))
					.optional()
					.orElse(null);
			if (numero != null && !perfil.daInstancia(numero.instancia())) {
				// Número do outro perfil que sobrou na tabela: nada sai pela instância dele. O lembrete fica como está
				if (deOutroPerfil.add(lembrete.id())) {
					log.error("Lembrete {} ignorado: a instância {} do número da conversa é do outro perfil", lembrete.id(),
							numero.instancia());
				}
				return null;
			}
			double atraso = Duration.between(momento, agora).toMillis() / 1000.0;
			if (numero == null || !numero.ativo() || "desconectado".equals(numero.status())) {
				if (atraso > DESISTIR_SEGUNDOS) {
					jdbc.sql("UPDATE lembrete SET cancelado = TRUE WHERE id = ? AND disparado_em IS NULL").param(lembrete.id())
							.update();
					log.warn("Lembrete {} cancelado: o número da conversa ficou mais de 24 h sem poder enviar", lembrete.id());
				}
				return null;
			}
			String aviso = "⏰ Lembrete: " + lembrete.texto();
			// Bot estava fora do ar na hora marcada: envia assim que voltar, avisando
			if (atraso > ATRASO_COM_AVISO_SEGUNDOS) {
				aviso += "\n(era para " + momento.format(DIA_E_HORA) + "; eu estava fora do ar)";
			}
			var reserva = locks.reservar(numero.id(), lembrete.jid());
			var terminou = new CompletableFuture<Void>();
			String texto = aviso;
			try {
				Thread thread = Thread.ofVirtual().name("lembrete-" + lembrete.id()).unstarted(ContextoDoCliente.propagar(() -> {
					try {
						disparar(lembrete, numero, texto, reserva);
					}
					finally {
						emAndamento.remove(lembrete.id());
						terminou.complete(null);
					}
				}));
				emAndamento.put(lembrete.id(), new Disparo(thread, terminou));
				thread.start();
			}
			catch (RuntimeException erro) {
				emAndamento.remove(lembrete.id());
				reserva.cancelar();
				throw erro;
			}
			return terminou;
		}
		catch (Exception erro) {
			log.error("Falha ao disparar o lembrete {}", lembrete.id(), erro);
			return null;
		}
	}

	private static LocalDateTime lerMomento(String texto) {
		return LocalDateTime.parse(texto.replace(' ', 'T'));
	}

	/** Na thread do disparo: espera o lock, relê se continua pendente, envia sob a trava e só então marca. */
	private void disparar(Vencido lembrete, NumeroDoCanal numero, String aviso, LocksDeConversa.Reserva reserva) {
		try {
			reserva.executar(() -> {
				// Enquanto esperava o lock (uma resposta em andamento), o lembrete pode ter sido cancelado
				boolean pendente = jdbc.sql("SELECT 1 FROM lembrete WHERE id = ? AND disparado_em IS NULL AND NOT cancelado")
						.param(lembrete.id()).query(Integer.class).optional().isPresent();
				if (!pendente) {
					return null;
				}
				// Só marca se chegou; senão tenta de novo na próxima volta. Com a trava de envio do jid, como as respostas:
				// outro número que confira a origem espera o registro deste envio
				Envio enviado = travas.comTrava(lembrete.jid(), numero.id(), aviso,
						() -> canais.doNumero(numero).enviarTexto(lembrete.jid(), aviso, lembrete.conversaId()));
				if (enviado.ok()) {
					jdbc.sql("UPDATE lembrete SET disparado_em = ? WHERE id = ?")
							.param(LocalDateTime.now(relogio).format(SEGUNDOS)).param(lembrete.id()).update();
				}
				return null;
			});
		}
		catch (CancellationException cancelado) {
			// Se o envio já tinha saído, o marcar não rodou: o lembrete sai de novo na próxima subida
			log.warn("Disparo do lembrete {} cancelado no meio (desligamento do bot)", lembrete.id());
		}
		catch (Exception erro) {
			log.error("Falha ao disparar o lembrete {}", lembrete.id(), erro);
		}
	}

	// --- laço e desligamento ---

	@Override
	public void start() {
		if (!ligadas || perfil.atendimento() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-de-lembretes").start(() -> {
			while (rodando) {
				try {
					verificarUmaVez();
				}
				catch (CancellationException parando) {
					return;
				}
				catch (RuntimeException erro) {
					log.error("Falha ao verificar lembretes", erro);
				}
				try {
					Thread.sleep(30_000);
				}
				catch (InterruptedException interrompido) {
					return;
				}
			}
		});
	}

	/**
	 * O desligamento: para o laço primeiro; espera os disparos em andamento até 20 s e interrompe o resto (cancelar no meio do
	 * envio deixaria o lembrete pendente, e ele sairia de novo depois do deploy).
	 */
	@Override
	public void stop(Runnable callback) {
		rodando = false;
		Thread t = laco;
		if (t != null) {
			t.interrupt();
		}
		// Espera o prazo fora da thread do Spring: a Central (mesma fase) espera em paralelo
		Thread.ofPlatform().name("desligamento-de-lembretes").start(() -> {
			try {
				stop();
			}
			finally {
				callback.run();
			}
		});
	}

	@Override
	public void stop() {
		rodando = false;
		Thread t = laco;
		if (t != null) {
			t.interrupt();
			try {
				t.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
			laco = null;
		}
		List<Disparo> disparos = new ArrayList<>(emAndamento.values());
		if (disparos.isEmpty()) {
			return;
		}
		try {
			CompletableFuture.allOf(disparos.stream().map(Disparo::terminou).toArray(CompletableFuture[]::new))
					.get(PRAZO_NO_DESLIGAMENTO_S, TimeUnit.SECONDS);
		}
		catch (TimeoutException estourou) {
			var restantes = disparos.stream().filter(d -> !d.terminou().isDone()).toList();
			restantes.forEach(d -> d.thread().interrupt());
			log.warn("{} disparo(s) de lembrete não terminaram em {} s e foram cancelados", restantes.size(),
					PRAZO_NO_DESLIGAMENTO_S);
			restantes.forEach(d -> {
				try {
					d.terminou().get(10, TimeUnit.SECONDS);
				}
				catch (Exception ignorado) {
					// já interrompidos: o que sobrar morre com o processo
				}
			});
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
		catch (ExecutionException impossivel) {
			log.error("Falha ao encerrar os lembretes", impossivel);
		}
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		// Fase alta: sobe por último e, no desligamento, para primeiro (antes de o banco e o canal irem embora)
		return Integer.MAX_VALUE - 1000;
	}
}
