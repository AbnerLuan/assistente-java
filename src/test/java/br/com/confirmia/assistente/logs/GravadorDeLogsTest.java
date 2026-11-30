package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Spec 18b, D6 (CA18.9): o appender do Logback que grava o {@code log_servidor}, porte de {@code py:tests/painel/test_spec30_registro.py}
 * (CA30.1, 30.3, 30.4, 30.5 e 30.9) com banco em arquivo temporário, {@link RelogioDeTeste} e um {@code LoggerContext} só do teste.
 * Nenhuma rede; nenhum Spring.
 *
 * <p>
 * Interface de producao esperada: {@code GravadorDeLogs(String urlJdbc, MascaraDoRegistro, Clock, Config)} (appender do Logback, com a
 * conexao propria da thread de gravacao), {@code liberar()} (depois da conferencia do schema; antes disso os itens esperam na fila),
 * {@code encerrar(Duration)}, {@code contadores()} e as constantes do Python. Um log com o marcador {@code FATAL} vira CRITICAL.
 */
@Timeout(120)
class GravadorDeLogsTest {

	private static final String PACOTE = "br.com.confirmia.assistente.teste18b";
	private static final Marker FATAL = MarkerFactory.getMarker("FATAL");
	private static final GravadorDeLogs.Config CURTO = new GravadorDeLogs.Config(Duration.ofMillis(10), Duration.ofMillis(50));

	private final RelogioDeTeste relogio = new RelogioDeTeste();
	private PostgresDeTeste.Banco banco;
	private javax.sql.DataSource dados;
	private HikariDataSource dadosDoGravador;
	private JdbcClient jdbc;
	private LoggerContext contexto;
	private GravadorDeLogs gravador;
	private ListAppender<ILoggingEvent> espiao;
	private PrintStream stderrOriginal;
	private ByteArrayOutputStream stderr;

	@BeforeEach
	void montar() throws Exception {
		// Um banco só deste teste (cópia do modelo migrado): o teste da tabela ausente e o da falta de permissão mexem nele
		banco = PostgresDeTeste.migrado();
		dados = banco.poolDaApp(RelogioDeTeste.ZONA);
		dadosDoGravador = banco.poolCruDaApp(RelogioDeTeste.ZONA);
		jdbc = JdbcClient.create(dados);
		stderrOriginal = System.err;
		stderr = new ByteArrayOutputStream();
		System.setErr(new PrintStream(stderr, true, StandardCharsets.UTF_8));
		contexto = new LoggerContext();
		contexto.setName("teste-18b");
		contexto.start();
		gravador = novoGravador();
		espiao = new ListAppender<>();
		espiao.setContext(contexto);
		espiao.start();
		raiz().setLevel(Level.DEBUG);
		raiz().addAppender(gravador);
		raiz().addAppender(espiao);
	}

	@AfterEach
	void desmontar() {
		try {
			gravador.encerrar(Duration.ofSeconds(2));
		}
		catch (RuntimeException ignorado) {
			// o stub ainda nao implementa: o teste ja falhou pelo seu motivo
		}
		contexto.stop();
		System.setErr(stderrOriginal);
		dadosDoGravador.close();
		if (dados instanceof AutoCloseable fechavel) {
			try {
				fechavel.close();
			}
			catch (Exception ignorado) {
				// o pool do teste
			}
		}
	}

	private GravadorDeLogs novoGravador() {
		var g = new GravadorDeLogs(dadosDoGravador, new MascaraDoRegistro(Map.of(), i -> "tok-" + i, relogio.monotonico()), relogio, CURTO);
		g.setContext(contexto);
		g.setName("gravador-18b");
		g.start();
		return g;
	}

	private Logger raiz() {
		return contexto.getLogger(Logger.ROOT_LOGGER_NAME);
	}

	private Logger app() {
		return contexto.getLogger(PACOTE);
	}

	private List<Map<String, Object>> linhas() {
		return jdbc.sql("SELECT * FROM log_servidor ORDER BY id").query().listOfRows();
	}

	private long contar() {
		return jdbc.sql("SELECT count(*) FROM log_servidor").query(Long.class).single();
	}

	private static void esperar(String o_que, BooleanSupplier condicao) {
		long limite = System.nanoTime() + Duration.ofSeconds(15).toNanos();
		while (System.nanoTime() < limite) {
			if (condicao.getAsBoolean()) {
				return;
			}
			try {
				Thread.sleep(10);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(erro);
			}
		}
		assertThat(condicao.getAsBoolean()).as("condicao nao atingida em 15 s: " + o_que).isTrue();
	}

	private void aguardarLinhas(long n) {
		esperar(n + " linhas", () -> contar() >= n);
	}

	private void nadaMais(long esperado) throws InterruptedException {
		Thread.sleep(400);
		assertThat(contar()).isEqualTo(esperado);
	}

	// --- CA18.9: o que entra ---

	@Test
	void ca18_9_info_do_pacote_da_aplicacao_vira_linha_com_origem_assistente() {
		gravador.liberar();
		// com milissegundo diferente de zero a borda devolve o .SSS (com segundos exatos, a linha volta como foi escrita)
		relogio.avancar(Duration.ofMillis(123));
		app().info("ola mundo");
		aguardarLinhas(1);
		var l = linhas().getFirst();
		assertThat(l.get("nivel")).isEqualTo("INFO");
		assertThat(l.get("origem")).isEqualTo("assistente");
		assertThat(l.get("mensagem")).isEqualTo("ola mundo");
		assertThat(l.get("traceback")).isNull();
		assertThat((String) l.get("criado_em")).isEqualTo("2026-10-12T10:00:00.123");
	}

	@Test
	void cao6_o_registro_leva_o_cliente_ligado_na_thread_de_quem_logou_e_sem_cliente_fica_nulo() {
		gravador.liberar();
		app().info("do sistema");
		ContextoDoCliente.executar(new IdDoCliente(7), () -> {
			app().info("do cliente sete");
			return null;
		});
		ContextoDoCliente.executar(new IdDoCliente(8), () -> {
			app().warn("do cliente oito");
			return null;
		});
		app().info("de novo do sistema");
		aguardarLinhas(4);
		var porMensagem = linhas().stream().collect(
				java.util.stream.Collectors.toMap(l -> (String) l.get("mensagem"), l -> l.get("cliente_id") == null ? "" : l.get("cliente_id").toString()));
		assertThat(porMensagem).containsEntry("do sistema", "").containsEntry("do cliente sete", "7").containsEntry("do cliente oito", "8")
				.containsEntry("de novo do sistema", "");
	}

	@Test
	void ca18_9_log_de_outro_pacote_grava_o_nome_do_proprio_logger() {
		gravador.liberar();
		contexto.getLogger("org.springframework.web.servlet.DispatcherServlet").info("iniciado");
		aguardarLinhas(1);
		assertThat(linhas().getFirst().get("origem")).isEqualTo("org.springframework.web.servlet.DispatcherServlet");
	}

	@Test
	void ca18_9_debug_e_trace_nao_viram_linha() throws Exception {
		gravador.liberar();
		app().debug("debug");
		app().trace("trace");
		app().info("so este");
		aguardarLinhas(1);
		nadaMais(1);
		assertThat(linhas().getFirst().get("mensagem")).isEqualTo("so este");
	}

	@Test
	void ca18_9_warn_error_e_fatal_viram_warning_error_e_critical() {
		gravador.liberar();
		app().warn("w");
		app().error("e");
		app().error(FATAL, "f");
		aguardarLinhas(3);
		assertThat(linhas()).extracting(l -> l.get("nivel")).containsExactly("WARNING", "ERROR", "CRITICAL");
	}

	@Test
	void ca18_9_error_com_excecao_traz_o_traceback() {
		gravador.liberar();
		app().error("falhou", new IllegalStateException("causa-sintetica"));
		aguardarLinhas(1);
		var l = linhas().getFirst();
		assertThat((String) l.get("traceback")).contains("IllegalStateException").contains("causa-sintetica");
		assertThat(l.get("mensagem")).isEqualTo("falhou");
	}

	@Test
	void ca18_9_unicode_emoji_rtl_e_cjk_ficam_intactos() {
		gravador.liberar();
		String texto = "ação 🚀 ‮RTL‬ 日本 z";
		app().info(texto);
		aguardarLinhas(1);
		assertThat(linhas().getFirst().get("mensagem")).isEqualTo(texto);
	}

	@Test
	void ca18_9_surrogate_solto_nao_quebra_a_gravacao() {
		gravador.liberar();
		app().info("lixo \uD800 aqui");
		app().info("depois");
		app().error("falha", new RuntimeException("erro com \uDC80 dentro"));
		aguardarLinhas(3);
		var l = linhas();
		assertThat((String) l.get(0).get("mensagem")).contains("\\ud800");
		assertThat(l.get(1).get("mensagem")).isEqualTo("depois");
		assertThat((String) l.get(2).get("traceback")).contains("\\udc80");
		assertThat(gravador.contadores().errosDeGravacao()).isZero();
	}

	@Test
	void ca18_9_mensagem_passa_pela_mascara_e_pelo_token_no_log() {
		gravador.liberar();
		app().info("POST /webhook/evolution/inst/segredo-do-token-99 e Authorization: Bearer abc.def");
		aguardarLinhas(1);
		String m = (String) linhas().getFirst().get("mensagem");
		assertThat(m).doesNotContain("segredo-do-token-99").doesNotContain("abc.def");
	}

	// --- CA18.9: cortes ---

	@Test
	void ca18_9_mensagem_no_limite_exato_nao_corta_e_um_a_mais_corta_contando_pontos_de_codigo() {
		gravador.liberar();
		String exata = "🎉".repeat(GravadorDeLogs.MAX_MENSAGEM);
		app().info(exata);
		app().info(exata + "x");
		aguardarLinhas(2);
		String a = (String) linhas().get(0).get("mensagem");
		String b = (String) linhas().get(1).get("mensagem");
		assertThat(a).isEqualTo(exata);
		assertThat(b).isEqualTo(exata + GravadorDeLogs.MARCA_CORTE);
		assertThat(b.codePointCount(0, b.length())).isEqualTo(GravadorDeLogs.MAX_MENSAGEM + GravadorDeLogs.MARCA_CORTE.length());
	}

	@Test
	void ca18_9_traceback_acima_de_32_kib_corta_com_a_marca_e_o_pequeno_nao_tem_marca() {
		gravador.liberar();
		app().error("grande", new RuntimeException("x".repeat(GravadorDeLogs.MAX_TRACEBACK + 1)));
		app().error("pequeno", new RuntimeException("curto"));
		aguardarLinhas(2);
		String grande = (String) linhas().get(0).get("traceback");
		String pequeno = (String) linhas().get(1).get("traceback");
		assertThat(grande).endsWith(GravadorDeLogs.MARCA_CORTE);
		assertThat(grande.codePointCount(0, grande.length())).isEqualTo(GravadorDeLogs.MAX_TRACEBACK + GravadorDeLogs.MARCA_CORTE.length());
		assertThat(pequeno).doesNotContain(GravadorDeLogs.MARCA_CORTE);
	}

	// --- CA18.9: teto ---

	private void semearDeHoje(int n) {
		String dia = LocalDateTime.now(relogio).toLocalDate().toString();
		jdbc.sql("WITH RECURSIVE c(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM c WHERE x < " + n + ") INSERT INTO log_servidor "
				+ "(criado_em, nivel, origem, mensagem) SELECT '" + dia + "T08:00:00.000', 'INFO', 'x', 'antes ' || x FROM c").update();
	}

	@Test
	void ca18_9_teto_com_49999_de_hoje_o_2o_log_gera_um_unico_aviso_e_o_3o_nao_e_gravado() throws Exception {
		semearDeHoje(49_999);
		gravador.liberar();
		app().info("primeiro");
		aguardarLinhas(50_000);
		app().info("segundo");
		app().info("terceiro");
		esperar("o aviso do teto", () -> !avisos().isEmpty());
		nadaMais(50_001);
		assertThat(avisos()).hasSize(1);
		assertThat((String) avisos().getFirst().get("mensagem"))
				.contains("teto diário de logs atingido (50000 registros); o resto do dia só vai para o console");
		assertThat(jdbc.sql("SELECT count(*) FROM log_servidor WHERE mensagem IN ('segundo', 'terceiro')").query(Long.class).single()).isZero();
		assertThat(gravador.contadores().descartadosTeto()).isEqualTo(2);
	}

	@Test
	void ca18_9_no_dia_seguinte_pelo_relogio_volta_a_gravar_e_o_teto_vale_de_novo() throws Exception {
		semearDeHoje(49_999);
		gravador.liberar();
		app().info("primeiro");
		app().info("segundo");
		esperar("o aviso do teto", () -> !avisos().isEmpty());
		relogio.definir(RelogioDeTeste.INICIO.plusDays(1));
		app().info("dia 2 a");
		aguardarLinhas(50_002);
		assertThat(jdbc.sql("SELECT count(*) FROM log_servidor WHERE mensagem = 'dia 2 a'").query(Long.class).single()).isEqualTo(1);
	}

	private List<Map<String, Object>> avisos() {
		return jdbc.sql("SELECT * FROM log_servidor WHERE nivel = 'WARNING' AND mensagem LIKE 'teto diário%'").query().listOfRows();
	}

	// --- CA18.9: fila e banco ---

	@Test
	void ca18_9_fila_cheia_descarta_o_item_e_conta() {
		for (int i = 0; i < GravadorDeLogs.FILA_MAX + 7; i++) {
			app().info("m" + i);
		}
		assertThat(gravador.contadores().descartadosFila()).isEqualTo(7);
		gravador.liberar();
		aguardarLinhas(GravadorDeLogs.FILA_MAX);
		assertThat(contar()).isEqualTo(GravadorDeLogs.FILA_MAX);
	}

	@Test
	void ca18_9_com_a_tabela_ausente_os_itens_esperam_e_sao_gravados_quando_ela_aparece() throws Exception {
		comoDono("ALTER TABLE log_servidor RENAME TO log_servidor_ausente");
		gravador.liberar();
		app().info("a");
		app().info("b");
		app().warn("c");
		Thread.sleep(300);
		assertThat(gravador.contadores().errosDeGravacao()).as("tabela ausente espera, nao conta como erro de gravacao").isZero();
		comoDono("ALTER TABLE log_servidor_ausente RENAME TO log_servidor");
		aguardarLinhas(3);
		assertThat(linhas()).extracting(l -> l.get("mensagem")).containsExactly("a", "b", "c");
	}

	/** O banco que recusa a gravação nas 3 tentativas (sem permissão de INSERT, como "banco travado" no SQLite); a F1c troca só o jeito de falhar. */
	@Test
	void ca18_9_banco_recusando_nas_3_tentativas_vai_para_o_stderr_como_descartado_e_o_processo_segue() throws Exception {
		gravador.liberar();
		comoDono("REVOKE INSERT ON log_servidor FROM " + PostgresDeTeste.APP);
		try {
			app().info("durante a trava");
			esperar("o erro de gravacao", () -> gravador.contadores().errosDeGravacao() >= 1);
			esperar("o aviso no stderr", () -> stderr.toString(StandardCharsets.UTF_8).toLowerCase().contains("descart"));
		}
		finally {
			comoDono("GRANT INSERT ON log_servidor TO " + PostgresDeTeste.APP);
		}
		assertThat(linhas()).extracting(l -> l.get("mensagem")).doesNotContain("durante a trava");
		app().info("depois da trava");
		aguardarLinhas(1);
		assertThat(linhas().getFirst().get("mensagem")).isEqualTo("depois da trava");
	}

	@Test
	void ca18_9_o_appender_nunca_grava_log_de_si_mesmo() throws Exception {
		gravador.liberar();
		contexto.getLogger(GravadorDeLogs.class).info("log de dentro do appender");
		contexto.getLogger(GravadorDeLogs.class).error("erro de dentro do appender");
		app().info("de fora");
		aguardarLinhas(1);
		nadaMais(1);
		assertThat(linhas().getFirst().get("mensagem")).isEqualTo("de fora");
	}

	@Test
	void ca18_9_erro_de_gravacao_nao_gera_log_do_proprio_gravador() throws Exception {
		gravador.liberar();
		comoDono("REVOKE INSERT ON log_servidor FROM " + PostgresDeTeste.APP);
		try {
			app().info("x");
			esperar("o erro de gravacao", () -> gravador.contadores().errosDeGravacao() >= 1);
		}
		finally {
			comoDono("GRANT INSERT ON log_servidor TO " + PostgresDeTeste.APP);
		}
		assertThat(espiao.list).extracting(ILoggingEvent::getLoggerName).noneMatch(n -> n.contains("GravadorDeLogs"));
	}

	private void comoDono(String sql) throws Exception {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement()) {
			s.execute(sql);
		}
	}

	@Test
	void ca18_9_muitas_threads_gravando_nao_perdem_nem_duplicam() throws Exception {
		gravador.liberar();
		int threads = 8;
		int cada = 150;
		var largada = new CountDownLatch(1);
		var pool = new Thread[threads];
		for (int t = 0; t < threads; t++) {
			int n = t;
			pool[t] = new Thread(Propaga.run(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException erro) {
					return;
				}
				for (int i = 0; i < cada; i++) {
					app().info("t" + n + "-" + i);
				}
			}));
			pool[t].start();
		}
		largada.countDown();
		for (Thread t : pool) {
			t.join();
		}
		aguardarLinhas((long) threads * cada);
		nadaMais((long) threads * cada);
		assertThat(jdbc.sql("SELECT count(DISTINCT mensagem) FROM log_servidor").query(Long.class).single()).isEqualTo(threads * cada);
	}

	// --- CA18.9: desligamento e a conferencia do schema ---

	@Test
	void ca18_9_encerrar_grava_uma_fila_de_500_itens_em_menos_de_5_segundos() {
		gravador.liberar();
		for (int i = 0; i < 500; i++) {
			app().info("fila " + i);
		}
		long inicio = System.nanoTime();
		gravador.encerrar(GravadorDeLogs.PRAZO_LOGS_NO_DESLIGAMENTO);
		assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(5));
		assertThat(contar()).isEqualTo(500);
	}

	@Test
	void ca18_9_encerrar_duas_vezes_nao_levanta() {
		gravador.liberar();
		gravador.encerrar(Duration.ofSeconds(1));
		gravador.encerrar(Duration.ofSeconds(1));
	}

	@Test
	void ca18_9_o_que_foi_logado_antes_da_conferencia_so_e_gravado_depois_de_liberar() throws Exception {
		app().info("antes da conferencia");
		Thread.sleep(300);
		assertThat(contar()).isZero();
		gravador.liberar();
		aguardarLinhas(1);
		assertThat(linhas().getFirst().get("mensagem")).isEqualTo("antes da conferencia");
	}

	@Test
	void ca18_9_subida_recusada_descarta_a_fila_sem_gravar() throws Exception {
		app().info("de uma subida recusada");
		gravador.encerrar(Duration.ofSeconds(1));
		Thread.sleep(200);
		assertThat(contar()).as("sem liberar(), o encerrar descarta a fila").isZero();
	}

	@Test
	void ca18_9_constantes_do_python() {
		assertThat(GravadorDeLogs.FILA_MAX).isEqualTo(10_000);
		assertThat(GravadorDeLogs.TETO_DIARIO).isEqualTo(50_000);
		assertThat(GravadorDeLogs.MAX_MENSAGEM).isEqualTo(8 * 1024);
		assertThat(GravadorDeLogs.MAX_TRACEBACK).isEqualTo(32 * 1024);
		assertThat(GravadorDeLogs.LOTE).isEqualTo(200);
		assertThat(GravadorDeLogs.TENTATIVAS_POR_LOTE).isEqualTo(3);
		assertThat(GravadorDeLogs.DIAS_RETENCAO).isEqualTo(7);
		assertThat(GravadorDeLogs.PRAZO_LOGS_NO_DESLIGAMENTO).isEqualTo(Duration.ofSeconds(5));
	}
}
