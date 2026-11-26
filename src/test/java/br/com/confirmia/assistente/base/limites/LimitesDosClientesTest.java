package br.com.confirmia.assistente.base.limites;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.cliente.ClienteNaConexao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.limites.AvisosDeLimite.Tipo;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente.Limites;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Os limites por cliente (spec F3, F3b): CAF3.15 (privilégios, semente do cliente 1), CAF3.16 (padrões e linha própria), CAF3.17 (custo do mês, 80% e
 * 100%, uso de A fora da conta de B, virada do mês), CAF3.19 e CAF3.20 (mensagens por hora e envio em massa do dia), CAF3.21 (um aviso só) e os casos de
 * quebra (limite zero, negativo). Pool de uma conexão como o de produção, sem passar pelo Spring.
 */
class LimitesDosClientesTest {

	private static final long A = 1;
	private static final long B = 2;
	private static Banco banco;
	private static HikariDataSource pool;
	private static JdbcClient jdbc;
	private static final RelogioDeTeste relogio = new RelogioDeTeste();
	private static LimitesDoCliente limites;
	private static ConsumoDoCliente consumo;
	private static AvisosDeLimite avisos;
	private static PortaoDosLimites portao;

	private ListAppender<ILoggingEvent> eventos;
	private Logger logger;

	@BeforeAll
	static void montar() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		// número, lote e o resto de cada cliente (os pais de mensagem_enviada e de atendimento_envio_item)
		banco.semearComoDono(A, SementeDeTodasAsTabelas.doCliente(A));
		banco.semearComoDono(B, SementeDeTodasAsTabelas.doCliente(B));
		pool = banco.poolSemClienteDaApp(RelogioDeTeste.ZONA);
		jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, RelogioDeTeste.ZONA)));
		limites = new LimitesDoCliente(jdbc, PropriedadesDosLimites.valoresDeSempre());
		consumo = new ConsumoDoCliente(jdbc, relogio);
		avisos = new AvisosDeLimite(jdbc, relogio);
		portao = new PortaoDosLimites(limites, consumo, avisos, PropriedadesDosLimites.valoresDeSempre(), relogio);
	}

	@AfterAll
	static void fechar() {
		pool.close();
	}

	@BeforeEach
	void limpar() throws SQLException {
		relogio.definir(LocalDateTime.of(2026, 11, 25, 10, 0, 0));
		// B nasce sem linha de limite e sem consumo; a linha do cliente 1 da V8 fica
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("DELETE FROM aviso_de_limite");
			s.execute("DELETE FROM limite_do_cliente WHERE tenant_id <> 1");
			s.execute("DELETE FROM uso");
			s.execute("DELETE FROM mensagem_enviada");
			s.execute("DELETE FROM atendimento_envio_item");
		}
		eventos = new ListAppender<>();
		eventos.start();
		logger = (Logger) LoggerFactory.getLogger(AvisosDeLimite.class);
		logger.addAppender(eventos);
	}

	@AfterEach
	void soltar() {
		logger.detachAppender(eventos);
	}

	private static <T> T como(long cliente, java.util.concurrent.Callable<T> acao) {
		return ContextoDoCliente.executar(new IdDoCliente(cliente), acao);
	}

	private static void comoDono(long cliente, String... comandos) {
		banco.semearComoDono(cliente, comandos);
	}

	private static long contar(String consulta) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static String tentarComoApp(long cliente, String comando) throws SQLException {
		try (Connection c = banco.comoAppDoCliente(cliente).getConnection(); Statement s = c.createStatement()) {
			c.setAutoCommit(false);
			try {
				return "afetou " + s.executeUpdate(comando);
			}
			catch (SQLException recusa) {
				return recusa.getSQLState();
			}
			finally {
				c.rollback();
			}
		}
	}

	private static void usar(long cliente, String criadoEm, double custo) {
		como(cliente, () -> jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'atendimento_resposta', ?, ?)")
				.params(custo, criadoEm).update());
	}

	private static long avisosDoTipo(long cliente, String tipo, int limiar) throws SQLException {
		return contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = " + cliente + " AND tipo = '" + tipo + "' AND limiar = " + limiar);
	}

	private long warns() {
		return eventos.list.stream().filter(e -> e.getLevel() == Level.WARN).count();
	}

	private static String todosOsLogs(ListAppender<ILoggingEvent> eventos) {
		return eventos.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", (a, b) -> a + "\n" + b);
	}

	// --- CAF3.15 ---

	@Test
	void caf3_15_as_duas_tabelas_tem_rls_forcado_e_a_aplicacao_so_le_o_limite_e_le_e_insere_o_aviso() throws SQLException {
		for (String tabela : List.of("limite_do_cliente", "aviso_de_limite")) {
			assertThat(contar("SELECT count(*) FROM pg_class c JOIN pg_policy p ON p.polrelid = c.oid WHERE c.relname = '" + tabela
					+ "' AND c.relrowsecurity AND c.relforcerowsecurity AND p.polname = 'isolamento_por_cliente'")).as(tabela).isEqualTo(1);
		}
		assertThat(tentarComoApp(B, "INSERT INTO limite_do_cliente (mensagens_por_hora) VALUES (1)")).isEqualTo("42501");
		assertThat(tentarComoApp(A, "UPDATE limite_do_cliente SET mensagens_por_hora = 1")).isEqualTo("42501");
		assertThat(tentarComoApp(A, "DELETE FROM limite_do_cliente")).isEqualTo("42501");
		assertThat(tentarComoApp(A, "UPDATE aviso_de_limite SET valor = 1")).isEqualTo("42501");
		assertThat(tentarComoApp(A, "DELETE FROM aviso_de_limite")).isEqualTo("42501");
		assertThat(
				tentarComoApp(A, "INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('custo_ia_mes', 'x', 80, 1, 2, now())"))
				.isEqualTo("afetou 1");
		// a recusa do cliente de outro dono: a política (WITH CHECK) barra o tenant_id alheio
		assertThat(tentarComoApp(A,
				"INSERT INTO aviso_de_limite (tenant_id, tipo, periodo, limiar, valor, limite, criado_em) VALUES (2, 'custo_ia_mes', 'x', 80, 1, 2, now())"))
				.isEqualTo("42501");
	}

	@Test
	void caf3_15_o_cliente_1_nasce_com_a_linha_de_limites_nulos() throws SQLException {
		assertThat(contar("SELECT count(*) FROM limite_do_cliente WHERE tenant_id = 1 AND mensagens_por_hora IS NULL AND custo_ia_mes_usd IS NULL "
				+ "AND envio_em_massa_por_dia IS NULL")).isEqualTo(1);
	}

	@Test
	void os_limites_negativos_sao_recusados_pelo_check() {
		for (String coluna : List.of("mensagens_por_hora", "custo_ia_mes_usd", "envio_em_massa_por_dia")) {
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, " + coluna + ") VALUES (2, -1)"))
					.as(coluna).hasRootCauseInstanceOf(SQLException.class);
		}
	}

	// --- CAF3.16 ---

	@Test
	void caf3_16_sem_linha_valem_os_padroes_com_linha_valem_os_dela_e_nulo_e_sem_limite() {
		assertThat(como(B, limites::doCliente)).isEqualTo(new Limites(200, new BigDecimal("20"), 50));
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora, custo_ia_mes_usd) VALUES (2, 7, 12.5)");
		assertThat(como(B, limites::doCliente)).isEqualTo(new Limites(7, new BigDecimal("12.5000"), null));
		// o cliente A (linha toda nula) nunca lê a linha de B
		assertThat(como(A, limites::doCliente)).isEqualTo(new Limites(null, null, null));
		// sem cliente na conexão não há linha: falha fechada, os padrões
		assertThat(ContextoDoCliente.global(limites::doCliente)).isEqualTo(new Limites(200, new BigDecimal("20"), 50));
	}

	// --- CAF3.17 ---

	@Test
	void caf3_17_o_custo_do_mes_e_so_do_cliente_e_so_do_mes_do_relogio() {
		usar(B, "2026-11-02T10:00:00", 3);
		usar(B, "2026-11-20T10:00:00", 5);
		usar(B, "2026-10-31T23:59:59", 100);
		usar(A, "2026-11-20T10:00:00", 50);
		assertThat(como(B, consumo::custoDoMes)).isEqualByComparingTo("8");
		assertThat(como(A, consumo::custoDoMes)).isEqualByComparingTo("50");
	}

	@Test
	void caf3_17_80_por_cento_avisa_e_nao_bloqueia_100_por_cento_bloqueia_e_avisa() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-10T10:00:00", 7.9);
		usar(A, "2026-11-10T10:00:00", 50);
		assertThat(como(B, portao::custoEstourado)).isFalse();
		assertThat(avisosDoTipo(B, "custo_ia_mes", 80)).isZero();
		usar(B, "2026-11-11T10:00:00", 0.1);
		assertThat(como(B, portao::custoEstourado)).isFalse();
		assertThat(avisosDoTipo(B, "custo_ia_mes", 80)).isEqualTo(1);
		assertThat(avisosDoTipo(B, "custo_ia_mes", 100)).isZero();
		assertThat(como(B, portao::custoEstourado)).isFalse();
		assertThat(warns()).as("o aviso de 80% sai uma vez só").isEqualTo(1);
		usar(B, "2026-11-12T10:00:00", 2);
		assertThat(como(B, portao::custoEstourado)).isTrue();
		assertThat(avisosDoTipo(B, "custo_ia_mes", 100)).isEqualTo(1);
		assertThat(como(B, portao::custoEstourado)).isTrue();
		assertThat(warns()).isEqualTo(2);
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE periodo = '2026-11'")).isEqualTo(2);
		// o uso de A (US$ 50) não entra na conta de B, e A (sem limite) segue livre e sem aviso
		assertThat(como(A, portao::custoEstourado)).isFalse();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isZero();
		assertThat(todosOsLogs(eventos)).doesNotContain("Cliente B");
	}

	@Test
	void caf3_17_o_mes_vira_no_dia_1_no_fuso_da_instalacao() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-15T10:00:00", 10);
		relogio.definir(LocalDateTime.of(2026, 11, 30, 23, 59, 59));
		assertThat(como(B, portao::custoEstourado)).isTrue();
		relogio.definir(LocalDateTime.of(2026, 12, 1, 0, 0, 0));
		assertThat(como(B, portao::custoEstourado)).as("dezembro começa do zero").isFalse();
	}

	@Test
	void custo_zero_bloqueia_tudo_e_sem_limite_nada_bloqueia() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd, mensagens_por_hora, envio_em_massa_por_dia) VALUES (2, 0, 0, 0)");
		assertThat(como(B, portao::custoEstourado)).isTrue();
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		assertThat(como(B, portao::envioEmMassaBloqueado)).isTrue();
		assertThat(como(A, portao::custoEstourado)).isFalse();
		assertThat(como(A, portao::proativoBloqueado)).isFalse();
		assertThat(como(A, portao::envioEmMassaBloqueado)).isFalse();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isZero();
	}

	// --- CAF3.19 ---

	private static void enviou(long cliente, String waMsgId, String enviadaEm) {
		como(cliente, () -> jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, ?, ?)")
				.params(cliente * 100 + 1, waMsgId, enviadaEm).update());
	}

	@Test
	void caf3_19_mensagens_por_hora_so_do_cliente_em_janela_movel_e_com_aviso() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 3)");
		enviou(B, "w1", "2026-11-25T09:10:00");
		enviou(B, "w2", "2026-11-25T09:30:00");
		enviou(B, "w0", "2026-11-25T08:50:00");
		for (int i = 0; i < 5; i++) {
			enviou(A, "a" + i, "2026-11-25T09:40:00");
		}
		assertThat(como(B, consumo::mensagensNaUltimaHora)).as("a das 08:50 saiu da janela").isEqualTo(2);
		assertThat(como(B, portao::proativoBloqueado)).isFalse();
		enviou(B, "w3", "2026-11-25T09:50:00");
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		assertThat(contar(
				"SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'mensagens_por_hora' AND periodo = '2026-11-25T10' AND limiar = 100"))
				.isEqualTo(1);
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2")).isEqualTo(1);
		// a vaga abre quando sai da janela a 3ª mais recente (09:10 + 1 h)
		assertThat(como(B, portao::proativoLiberadoEm)).contains(LocalDateTime.of(2026, 11, 25, 10, 10, 0));
		// A não é afetado
		assertThat(como(A, portao::proativoBloqueado)).isFalse();
		// uma hora depois, nova hora, novo período, novo aviso
		relogio.definir(LocalDateTime.of(2026, 11, 25, 10, 20, 0));
		assertThat(como(B, portao::proativoBloqueado)).as("09:10 saiu; ficam 09:30 e 09:50").isFalse();
	}

	// --- CAF3.20 ---

	@Test
	void caf3_20_envio_em_massa_do_dia_soma_os_numeros_do_cliente_e_avisa() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, envio_em_massa_por_dia) VALUES (2, 2)");
		itemReservado(B, 201, 1, "enviado", "2026-11-25T08:00:00");
		assertThat(como(B, portao::envioEmMassaBloqueado)).isFalse();
		itemReservado(B, 201, 2, "incerto", "2026-11-25T09:00:00");
		itemReservado(B, 201, 3, "enviado", "2026-11-24T23:00:00");
		assertThat(como(B, consumo::envioEmMassaHoje)).as("o de ontem não conta").isEqualTo(2);
		assertThat(como(B, portao::envioEmMassaBloqueado)).isTrue();
		assertThat(
				contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'envio_em_massa_dia' AND periodo = '2026-11-25' AND limiar = 100"))
				.isEqualTo(1);
		relogio.definir(LocalDateTime.of(2026, 11, 26, 8, 0, 0));
		assertThat(como(B, portao::envioEmMassaBloqueado)).as("dia seguinte").isFalse();
	}

	private static void itemReservado(long cliente, long lote, int ordem, String estado, String reservadoEm) {
		como(cliente,
				() -> jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, estado, reservado_em, atualizado_em) VALUES (?, ?, ?, ?, ?, ?)")
						.params(lote, ordem, "t" + ordem, estado, reservadoEm, reservadoEm).update());
	}

	// --- CAF3.21 ---

	@Test
	void caf3_21_dois_processos_no_mesmo_limiar_deixam_uma_linha_e_um_warn() throws Exception {
		var segundoPool = banco.poolSemClienteDaApp(RelogioDeTeste.ZONA);
		try {
			var segundoJdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(segundoPool, RelogioDeTeste.ZONA)));
			var outro = new AvisosDeLimite(segundoJdbc, relogio);
			var largada = new CountDownLatch(1);
			var executor = Executors.newFixedThreadPool(2);
			var futuros = new ArrayList<Future<Boolean>>();
			for (AvisosDeLimite quem : List.of(avisos, outro)) {
				futuros.add(executor.submit(() -> {
					largada.await();
					return ContextoDoCliente.executar(new IdDoCliente(B),
							() -> quem.registrar(Tipo.CUSTO_IA_MES, "2026-11", 80, new BigDecimal("8"), new BigDecimal("10")));
				}));
			}
			largada.countDown();
			int inseriram = 0;
			for (var futuro : futuros) {
				if (futuro.get()) {
					inseriram++;
				}
			}
			executor.shutdown();
			assertThat(inseriram).isEqualTo(1);
			assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2")).isEqualTo(1);
			assertThat(warns()).isEqualTo(1);
		}
		finally {
			segundoPool.close();
		}
	}
}
