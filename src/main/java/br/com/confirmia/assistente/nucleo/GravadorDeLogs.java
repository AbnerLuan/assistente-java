package br.com.confirmia.assistente.nucleo;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;

/**
 * Grava o log_servidor (registro_logs.py, spec 18b D6): o appender só enfileira (fila limitada, nunca bloqueia, nunca loga) e uma
 * thread própria, com conexão própria, grava em lotes. Erro do gravador é contado e vai para o stderr, nunca para o próprio log.
 * Antes de enfileirar, os segredos saem ({@link MascaraDoRegistro}). Até o {@link #liberar()} (depois da conferência do schema) a fila
 * só acumula; {@link #encerrar} sem liberar descarta o que ficou.
 */
public class GravadorDeLogs extends AppenderBase<ILoggingEvent> {

	public static final int FILA_MAX = 10_000;
	public static final int TETO_DIARIO = 50_000;
	public static final int MAX_MENSAGEM = 8 * 1024;
	public static final int MAX_TRACEBACK = 32 * 1024;
	public static final String MARCA_CORTE = "… (cortado)";
	public static final int DIAS_RETENCAO = 7;
	public static final int LOTE = 200;
	public static final int TENTATIVAS_POR_LOTE = 3;
	public static final Duration PRAZO_LOGS_NO_DESLIGAMENTO = Duration.ofSeconds(5);

	private static final String PACOTE_DA_APLICACAO = "br.com.confirmia.assistente";
	private static final DateTimeFormatter MILISSEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");
	private static final String AVISO_DO_TETO = "teto diário de logs atingido (" + TETO_DIARIO
			+ " registros); o resto do dia só vai para o console";

	/** As pausas e o busy_timeout, para os testes não esperarem os 0,2 s, 0,5 s e 2 s de produção. */
	public record Config(Duration pausaEntreTentativas, Duration pausaTabelaAusente, Duration busyTimeout) {
		public static final Config PADRAO = new Config(Duration.ofMillis(200), Duration.ofMillis(500), Duration.ofSeconds(2));
	}

	public record Contadores(long descartadosFila, long descartadosTeto, long errosDeGravacao) {
	}

	private record Item(String criadoEm, String nivel, String origem, String mensagem, String detalhe) {
	}

	private final String urlJdbc;
	private final MascaraDoRegistro mascara;
	private final Clock relogio;
	private final Config config;
	private final ArrayBlockingQueue<Item> fila = new ArrayBlockingQueue<>(FILA_MAX);
	/** Itens aceitos e ainda não gravados nem descartados (o unfinished_tasks do Python). */
	private final AtomicInteger abertos = new AtomicInteger();
	private final AtomicLong descartadosFila = new AtomicLong();
	private final AtomicLong descartadosTeto = new AtomicLong();
	private final AtomicLong errosDeGravacao = new AtomicLong();
	private final Object estado = new Object();
	private String dia = "";
	private long aceitosNoDia;
	private long baseDoDia;
	private boolean avisoDoDia;
	private volatile boolean baseLida;
	private volatile boolean parar;
	private volatile boolean abandonar;
	private volatile Thread thread;

	/** @param urlJdbc o banco (conexão própria da thread de gravação) */
	public GravadorDeLogs(String urlJdbc, MascaraDoRegistro mascara, Clock relogio, Config config) {
		this.urlJdbc = urlJdbc;
		this.mascara = mascara;
		this.relogio = relogio;
		this.config = config;
	}

	// --- o appender ---

	@Override
	protected void append(ILoggingEvent evento) {
		try {
			String origemCrua = evento.getLoggerName();
			// Debug e trace não entram; a thread de gravação e o próprio gravador nunca se logam (o doAppend já barra o recursivo)
			if (evento.getLevel().toInt() < Level.INFO_INT || Thread.currentThread() == thread
					|| GravadorDeLogs.class.getName().equals(origemCrua)) {
				return;
			}
			String mensagem;
			try {
				mensagem = evento.getFormattedMessage();
			}
			catch (RuntimeException erro) {
				mensagem = String.valueOf(evento.getMessage());
			}
			String detalhe = evento.getThrowableProxy() == null ? null : ThrowableProxyUtil.asString(evento.getThrowableProxy());
			String criadoEm = LocalDateTime.now(relogio).format(MILISSEGUNDOS);
			if (admitir(criadoEm)) {
				String origem = origemCrua.equals(PACOTE_DA_APLICACAO) || origemCrua.startsWith(PACOTE_DA_APLICACAO + ".")
						? "assistente" : origemCrua;
				enfileirar(new Item(criadoEm, nivel(evento), semSurrogate(origem), preparar(mensagem, MAX_MENSAGEM),
						detalhe == null || detalhe.isEmpty() ? null : preparar(detalhe, MAX_TRACEBACK)));
			}
		}
		catch (RuntimeException erro) {
			erroParaStderr("falha ao enfileirar o log", erro);
		}
	}

	private static String nivel(ILoggingEvent evento) {
		int nivel = evento.getLevel().toInt();
		if (nivel >= Level.ERROR_INT) {
			boolean fatal = evento.getMarkerList() != null && evento.getMarkerList().stream().anyMatch(m -> "FATAL".equals(m.getName()));
			return fatal ? "CRITICAL" : "ERROR";
		}
		return nivel >= Level.WARN_INT ? "WARNING" : "INFO";
	}

	/** Token do webhook e segredos fora, surrogate solto escrito como o backslashreplace do Python, e o corte em pontos de código. */
	private String preparar(String texto, int limite) {
		String limpo = semSurrogate(mascara.mascarar(TokenNoLog.mascarar(texto)));
		return limpo.codePointCount(0, limpo.length()) <= limite ? limpo
				: limpo.substring(0, limpo.offsetByCodePoints(0, limite)) + MARCA_CORTE;
	}

	private static String semSurrogate(String texto) {
		StringBuilder saida = null;
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < texto.length() && Character.isLowSurrogate(texto.charAt(i + 1))) {
				if (saida != null) {
					saida.append(c).append(texto.charAt(i + 1));
				}
				i++;
			}
			else if (Character.isSurrogate(c)) {
				if (saida == null) {
					saida = new StringBuilder(texto.length() + 8).append(texto, 0, i);
				}
				saida.append("\\u").append(String.format("%04x", (int) c));
			}
			else if (saida != null) {
				saida.append(c);
			}
		}
		return saida == null ? texto : saida.toString();
	}

	private void enfileirar(Item item) {
		if (fila.offer(item)) {
			abertos.incrementAndGet();
		}
		else {
			descartadosFila.incrementAndGet();
		}
	}

	/** O teto de registros por dia. Passou dele: um único WARNING no dia e o resto é descartado. */
	private boolean admitir(String criadoEm) {
		boolean avisar;
		synchronized (estado) {
			String hoje = criadoEm.substring(0, 10);
			if (!hoje.equals(dia)) {
				dia = hoje;
				aceitosNoDia = 0;
				baseDoDia = 0;
				avisoDoDia = false;
			}
			if (baseDoDia + aceitosNoDia < TETO_DIARIO) {
				aceitosNoDia++;
				return true;
			}
			descartadosTeto.incrementAndGet();
			avisar = !avisoDoDia;
			avisoDoDia = true;
		}
		if (avisar) {
			enfileirar(new Item(criadoEm, "WARNING", "assistente", AVISO_DO_TETO, null));
		}
		return false;
	}

	public Contadores contadores() {
		return new Contadores(descartadosFila.get(), descartadosTeto.get(), errosDeGravacao.get());
	}

	private void erroParaStderr(String texto, Throwable erro) {
		errosDeGravacao.incrementAndGet();
		try {
			System.err.println("registro_logs: " + texto + (erro == null ? "" : ": " + erro.getClass().getSimpleName() + ": " + erro.getMessage()));
		}
		catch (RuntimeException stderrFechado) {
			// nada a fazer
		}
	}

	// --- a thread de gravação ---

	/** Chamado depois da conferência do schema (D4): antes disso os itens ficam na fila. */
	public synchronized void liberar() {
		if (thread != null) {
			return;
		}
		// A base do teto lida já aqui: o primeiro log depois do liberar() conta o que o dia já tinha
		try (Connection conexao = abrir()) {
			iniciarBaseDoDia(conexao);
		}
		catch (SQLException semTabela) {
			// a thread tenta de novo quando a tabela aparecer
		}
		var nova = new Thread(this::laco, "registro-logs");
		nova.setDaemon(true);
		thread = nova;
		nova.start();
	}

	private Connection abrir() throws SQLException {
		Connection conexao = DriverManager.getConnection(urlJdbc);
		try (Statement s = conexao.createStatement()) {
			s.execute("PRAGMA busy_timeout = " + config.busyTimeout().toMillis());
		}
		return conexao;
	}

	/** Reinício no meio do dia: o teto conta também o que esta instalação já gravou hoje. */
	private void iniciarBaseDoDia(Connection conexao) throws SQLException {
		String hoje = LocalDate.now(relogio).toString();
		long total;
		try (PreparedStatement p = conexao.prepareStatement("SELECT count(*) FROM log_servidor WHERE criado_em >= ?")) {
			p.setString(1, hoje);
			try (ResultSet r = p.executeQuery()) {
				r.next();
				total = r.getLong(1);
			}
		}
		synchronized (estado) {
			if (!hoje.equals(dia)) {
				dia = hoje;
				aceitosNoDia = 0;
				avisoDoDia = false;
			}
			baseDoDia = total;
			avisoDoDia = avisoDoDia || total > TETO_DIARIO;
		}
		baseLida = true;
	}

	private void gravar(Connection conexao, List<Item> itens) throws SQLException {
		try (Statement s = conexao.createStatement()) {
			s.execute("BEGIN IMMEDIATE");
		}
		try (PreparedStatement p = conexao.prepareStatement(
				"INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, traceback) VALUES (?, ?, ?, ?, ?)")) {
			for (Item item : itens) {
				p.setString(1, item.criadoEm());
				p.setString(2, item.nivel());
				p.setString(3, item.origem());
				p.setString(4, item.mensagem());
				p.setString(5, item.detalhe());
				p.executeUpdate();
			}
		}
		catch (SQLException | RuntimeException erro) {
			try (Statement s = conexao.createStatement()) {
				s.execute("ROLLBACK");
			}
			catch (SQLException semTransacao) {
				// o SQLite já desfez sozinho
			}
			throw erro;
		}
		try (Statement s = conexao.createStatement()) {
			s.execute("COMMIT");
		}
	}

	private void laco() {
		Connection conexao = null;
		var pendente = new ArrayList<Item>();
		int tentativas = 0;
		while (!abandonar) {
			if (pendente.isEmpty()) {
				Item item;
				try {
					item = fila.poll(100, TimeUnit.MILLISECONDS);
				}
				catch (InterruptedException interrompida) {
					break;
				}
				if (item == null) {
					if (parar) {
						break;
					}
					continue;
				}
				pendente.add(item);
				fila.drainTo(pendente, LOTE - 1);
			}
			try {
				if (conexao == null) {
					conexao = abrir();
				}
				if (!baseLida) {
					iniciarBaseDoDia(conexao);
				}
				gravar(conexao, pendente);
			}
			catch (SQLException | RuntimeException erro) {
				if (String.valueOf(erro.getMessage()).contains("no such table")) {
					// As migrações ainda não rodaram: segura o lote e tenta de novo
					baseLida = false;
					dormir(config.pausaTabelaAusente());
					continue;
				}
				if (++tentativas < TENTATIVAS_POR_LOTE) {
					dormir(config.pausaEntreTentativas());
					continue;
				}
				erroParaStderr(pendente.size() + " registro(s) de log descartado(s) (falha ao gravar)", erro);
				fechar(conexao);
				conexao = null;
			}
			tentativas = 0;
			abertos.addAndGet(-pendente.size());
			pendente.clear();
		}
		fechar(conexao);
	}

	private static void dormir(Duration tempo) {
		try {
			Thread.sleep(tempo);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
	}

	private static void fechar(Connection conexao) {
		if (conexao != null) {
			try {
				conexao.close();
			}
			catch (SQLException ignorada) {
				// nada a fazer
			}
		}
	}

	/** Grava o que está na fila, por até o prazo; o que sobrar é descartado. Sem {@link #liberar()}, descarta tudo. */
	public void encerrar(Duration prazo) {
		Thread gravadora = thread;
		if (gravadora == null) {
			fila.clear();
			abertos.set(0);
			super.stop();
			return;
		}
		long limite = System.nanoTime() + Math.max(prazo.toNanos(), 0);
		while (abertos.get() > 0 && System.nanoTime() < limite && gravadora.isAlive()) {
			dormir(Duration.ofMillis(20));
		}
		parar = true;
		if (abertos.get() > 0) {
			abandonar = true;
		}
		try {
			gravadora.join(Math.max(TimeUnit.NANOSECONDS.toMillis(limite - System.nanoTime()), 100));
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
		if (gravadora.isAlive()) {
			abandonar = true;
		}
		super.stop();
	}
}
