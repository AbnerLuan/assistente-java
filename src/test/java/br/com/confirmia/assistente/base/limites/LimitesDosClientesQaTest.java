package br.com.confirmia.assistente.base.limites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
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
 * QA da F3b: ataques aos limites por cliente (bordas de janela, valores extremos, isolamento, concorrência, fuso com horário de verão). Banco próprio
 * (cópia do modelo), clientes A = 1 (sem limite), B = 2 e C = 3 criados aqui; nada depende do total de clientes do banco.
 */
class LimitesDosClientesQaTest {

	private static final long A = 1;
	private static final long B = 2;
	private static final long C = 3;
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
		banco.semearComoDono(C, "INSERT INTO cliente (id, nome) VALUES (3, 'C')");
		for (long c : new long[]{A, B, C}) {
			banco.semearComoDono(c, SementeDeTodasAsTabelas.doCliente(c));
		}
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

	private static <T> T como(long cliente, Callable<T> acao) {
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

	private static void enviou(long cliente, String waMsgId, String enviadaEm) {
		como(cliente, () -> jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, ?, ?)")
				.params(cliente * 100 + 1, waMsgId, enviadaEm).update());
	}

	private static void item(long cliente, int ordem, String estado, String reservadoEm) {
		como(cliente, () -> jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, estado, reservado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?)").params(cliente * 100 + 1, ordem, "t" + ordem, estado, reservadoEm, reservadoEm).update());
	}

	private long warns() {
		return eventos.list.stream().filter(e -> e.getLevel() == Level.WARN).count();
	}

	// --- CAF3.22: o cliente 1 com consumo gigante ---

	@Test
	void caf3_22_qa_cliente_1_com_consumo_gigante_nunca_bloqueia_e_nunca_avisa() throws SQLException {
		comoDono(A,
				"INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) SELECT 'j', 'm', 'resposta', 1000, '2026-11-20 10:00:00' FROM generate_series(1, 50)",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) SELECT 101, 'g' || i, '2026-11-25 09:30:00' FROM generate_series(1, 3000) i",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, estado, reservado_em, atualizado_em) "
						+ "SELECT 101, 1000 + i, 't' || i, 'enviado', '2026-11-25 08:00:00', '2026-11-25 08:00:00' FROM generate_series(1, 3000) i");
		assertThat(como(A, limites::doCliente)).isEqualTo(new Limites(null, null, null));
		assertThat(como(A, consumo::custoDoMes)).isGreaterThan(new BigDecimal("1000"));
		assertThat(como(A, portao::custoEstourado)).isFalse();
		assertThat(como(A, portao::proativoBloqueado)).isFalse();
		assertThat(como(A, portao::envioEmMassaBloqueado)).isFalse();
		assertThat(como(A, portao::proativoLiberadoEm)).isEmpty();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite")).isZero();
		assertThat(warns()).isZero();
	}

	// --- limites: extremos ---

	@Test
	void qa_limites_enormes_no_maximo_das_colunas_nao_bloqueiam_nem_estouram() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora, custo_ia_mes_usd, envio_em_massa_por_dia) "
				+ "VALUES (2, 2147483647, 99999999.9999, 2147483647)");
		usar(B, "2026-11-10T10:00:00", 5);
		enviou(B, "w1", "2026-11-25T09:30:00");
		assertThat(como(B, limites::doCliente)).isEqualTo(new Limites(Integer.MAX_VALUE, new BigDecimal("99999999.9999"), Integer.MAX_VALUE));
		assertThat(como(B, portao::custoEstourado)).isFalse();
		assertThat(como(B, portao::proativoBloqueado)).isFalse();
		assertThat(como(B, portao::envioEmMassaBloqueado)).isFalse();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite")).isZero();
	}

	@Test
	void qa_valor_acima_da_coluna_ou_negativo_e_recusado_pelo_banco() {
		assertThatThrownBy(() -> comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 100000000)"))
				.hasRootCauseInstanceOf(SQLException.class);
		assertThatThrownBy(() -> comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 2147483648)"))
				.hasRootCauseInstanceOf(SQLException.class);
		assertThatThrownBy(() -> comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, -0.0001)"))
				.hasRootCauseInstanceOf(SQLException.class);
	}

	@Disabled("achado QA (baixo): o CHECK (custo_ia_mes_usd >= 0) da V8 aceita NaN (numeric NaN > 0); LimitesDoCliente.doCliente lança DataIntegrityViolationException e derruba toda resposta do cliente. Falta AND custo_ia_mes_usd <> 'NaN' no CHECK")
	@Test
	void qa_limite_nan_no_numeric_ou_e_recusado_ou_nao_derruba_o_portao() {
		// o dono grava NaN por engano: numeric aceita 'NaN' e o CHECK (>= 0) pode deixar passar (NaN é maior que tudo no PostgreSQL)
		try {
			comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 'NaN')");
		}
		catch (RuntimeException recusado) {
			return;
		}
		assertThatCode(() -> como(B, portao::custoEstourado)).doesNotThrowAnyException();
	}

	// --- custo: NULL, negativo, NaN, arredondamento ---

	@Test
	void qa_uso_com_custo_nulo_e_recusado_pelo_banco() {
		assertThatThrownBy(() -> como(B, () -> jdbc
				.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'resposta', NULL, '2026-11-10T10:00:00')").update()))
				.hasRootCauseInstanceOf(SQLException.class);
	}

	@Test
	void qa_uso_de_custo_negativo_entra_na_soma_e_nao_gera_excecao() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-10T10:00:00", 12);
		assertThat(como(B, portao::custoEstourado)).isTrue();
		usar(B, "2026-11-11T10:00:00", -5);
		assertThat(como(B, consumo::custoDoMes)).isEqualByComparingTo("7");
		assertThat(como(B, portao::custoEstourado)).as("o estorno devolve o cliente ao limite (o aviso de 100% já gravado fica)").isFalse();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE limiar = 100")).isEqualTo(1);
	}

	@Disabled("achado QA (baixo): uso.custo_usd NaN (sem CHECK) faz ConsumoDoCliente.custoDoMes lançar NumberFormatException (BigDecimal.valueOf(NaN)) em toda resposta do ATENDIMENTO do cliente")
	@Test
	void qa_uso_com_custo_nan_nao_derruba_quem_pergunta_se_estourou() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		como(B, () -> jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'resposta', 'NaN'::float8, '2026-11-10T10:00:00')")
				.update());
		// custoEstourado roda no caminho de toda resposta do ATENDIMENTO: uma linha ruim não pode virar exceção em toda mensagem do cliente
		assertThatCode(() -> como(B, portao::custoEstourado)).doesNotThrowAnyException();
	}

	@Test
	void qa_custo_exatamente_no_limite_bloqueia_e_um_centavo_abaixo_nao() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-10T10:00:00", 9.99);
		assertThat(como(B, portao::custoEstourado)).isFalse();
		usar(B, "2026-11-10T11:00:00", 0.01);
		assertThat(como(B, consumo::custoDoMes)).isEqualByComparingTo("10");
		assertThat(como(B, portao::custoEstourado)).isTrue();
	}

	@Disabled("achado QA (baixo): soma double 0.1+0.7 = 0.7999999999999999 < 0.8: o uso exatamente no limite não bloqueia (compara double com numeric sem arredondar a 4 casas)")
	@Test
	void qa_custo_exatamente_no_limite_com_parcelas_de_ponto_flutuante() {
		// 0,1 + 0,7 deveria dar 0,8: o limite é "chegou ao teto", então o uso registrado exatamente no limite bloqueia
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 0.8)");
		usar(B, "2026-11-10T10:00:00", 0.1);
		usar(B, "2026-11-10T11:00:00", 0.7);
		assertThat(como(B, portao::custoEstourado)).as("soma real = " + como(B, consumo::custoDoMes)).isTrue();
	}

	@Test
	void qa_custo_de_tres_parcelas_de_um_decimo_no_limite_de_tres_decimos() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 0.3)");
		for (int i = 0; i < 3; i++) {
			usar(B, "2026-11-10T1" + i + ":00:00", 0.1);
		}
		assertThat(como(B, portao::custoEstourado)).as("0,1+0,1+0,1 = " + como(B, consumo::custoDoMes)).isTrue();
	}

	// --- mensagens por hora: borda da janela ---

	@Test
	void qa_mensagens_exatamente_no_limite_bloqueiam_e_uma_a_menos_nao() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 3)");
		enviou(B, "w1", "2026-11-25T09:30:00");
		enviou(B, "w2", "2026-11-25T09:31:00");
		assertThat(como(B, portao::proativoBloqueado)).isFalse();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite")).isZero();
		enviou(B, "w3", "2026-11-25T09:32:00");
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
	}

	@Test
	void qa_a_mensagem_de_exatamente_uma_hora_atras_ainda_conta_e_a_de_uma_hora_e_um_segundo_nao() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 1)");
		enviou(B, "w1", "2026-11-25T08:59:59");
		assertThat(como(B, consumo::mensagensNaUltimaHora)).as("10:00:00 - 1h = 09:00:00; 08:59:59 fora").isZero();
		assertThat(como(B, portao::proativoBloqueado)).isFalse();
		enviou(B, "w2", "2026-11-25T09:00:00");
		assertThat(como(B, consumo::mensagensNaUltimaHora)).as("a borda é inclusiva").isEqualTo(1);
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		assertThat(como(B, portao::proativoLiberadoEm)).contains(LocalDateTime.of(2026, 11, 25, 10, 0, 0));
	}

	@Test
	void qa_mensagens_por_hora_zero_bloqueia_sem_cair_na_conta_da_vaga() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 0)");
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		assertThat(como(B, portao::proativoLiberadoEm)).as("sem como calcular: o chamador usa +1 h").isEmpty();
	}

	@Test
	void qa_a_vaga_com_muito_acima_do_limite_e_a_da_n_esima_mais_recente() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 2)");
		enviou(B, "w1", "2026-11-25T09:05:00");
		enviou(B, "w2", "2026-11-25T09:10:00");
		enviou(B, "w3", "2026-11-25T09:20:00");
		enviou(B, "w4", "2026-11-25T09:40:00");
		// 4 na janela, teto 2: só há vaga quando restar 1 (saem 09:05, 09:10 e 09:20); a 2ª mais recente é 09:20, a vaga abre às 10:20
		assertThat(como(B, portao::proativoLiberadoEm)).contains(LocalDateTime.of(2026, 11, 25, 10, 20, 0));
	}

	@Test
	void qa_virada_da_hora_grava_aviso_novo_com_periodo_novo() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 1)");
		relogio.definir(LocalDateTime.of(2026, 11, 25, 9, 59, 59));
		enviou(B, "w1", "2026-11-25T09:59:00");
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		relogio.definir(LocalDateTime.of(2026, 11, 25, 10, 0, 0));
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tipo = 'mensagens_por_hora'")).isEqualTo(2);
		assertThat(contar("SELECT count(DISTINCT periodo) FROM aviso_de_limite")).isEqualTo(2);
	}

	// --- virada do mês / do dia no fuso da instalação ---

	@Test
	void qa_virada_do_mes_e_a_meia_noite_de_sao_paulo_e_nao_a_do_utc() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-30T23:30:00", 10);
		// 02:30Z de 1/12 ainda é 23:30 de 30/11 em São Paulo
		relogio.definir(Instant.parse("2026-12-01T02:30:00Z"));
		assertThat(como(B, portao::custoEstourado)).isTrue();
		relogio.definir(Instant.parse("2026-12-01T03:00:00Z"));
		assertThat(como(B, portao::custoEstourado)).as("dezembro em São Paulo").isFalse();
	}

	@Test
	void qa_o_uso_gravado_na_virada_exata_cai_no_mes_novo() {
		usar(B, "2026-11-30T23:59:59", 4);
		usar(B, "2026-12-01T00:00:00", 3);
		relogio.definir(LocalDateTime.of(2026, 12, 1, 0, 0, 1));
		assertThat(como(B, consumo::custoDoMes)).isEqualByComparingTo("3");
	}

	@Disabled("achado QA (baixo): ConsumoDoCliente.custoDoMes só tem limite inferior (criado_em >= dia 1): uso datado do mês seguinte entra no mês corrente")
	@Test
	void qa_o_uso_do_futuro_nao_conta_no_mes_corrente() {
		// sem teto superior na consulta, um uso datado de dezembro contaria em novembro (relógio atrasado, importação): conferir
		usar(B, "2026-11-30T23:59:59", 4);
		usar(B, "2026-12-01T00:00:00", 3);
		relogio.definir(LocalDateTime.of(2026, 11, 30, 23, 59, 59));
		assertThat(como(B, consumo::custoDoMes)).isEqualByComparingTo("4");
	}

	@Test
	void qa_virada_do_mes_grava_aviso_de_100_novo_em_dezembro() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-20T10:00:00", 10);
		assertThat(como(B, portao::custoEstourado)).isTrue();
		relogio.definir(LocalDateTime.of(2026, 12, 3, 10, 0, 0));
		usar(B, "2026-12-02T10:00:00", 11);
		assertThat(como(B, portao::custoEstourado)).isTrue();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE limiar = 100 AND periodo IN ('2026-11', '2026-12')")).isEqualTo(2);
	}

	@Test
	void qa_virada_do_dia_no_envio_em_massa_usa_o_dia_do_relogio() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, envio_em_massa_por_dia) VALUES (2, 1)");
		item(B, 1, "enviado", "2026-11-25T23:59:59");
		relogio.definir(LocalDateTime.of(2026, 11, 25, 23, 59, 59));
		assertThat(como(B, portao::envioEmMassaBloqueado)).isTrue();
		relogio.definir(LocalDateTime.of(2026, 11, 26, 0, 0, 0));
		assertThat(como(B, portao::envioEmMassaBloqueado)).isFalse();
	}

	@Test
	void qa_item_pendente_falho_pulado_ou_cancelado_nao_conta_no_teto_do_dia() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, envio_em_massa_por_dia) VALUES (2, 1)");
		item(B, 1, "pendente", "2026-11-25T08:00:00");
		item(B, 2, "falhou", "2026-11-25T08:00:00");
		item(B, 3, "pulado", "2026-11-25T08:00:00");
		item(B, 4, "cancelado", "2026-11-25T08:00:00");
		assertThat(como(B, consumo::envioEmMassaHoje)).isZero();
		assertThat(como(B, portao::envioEmMassaBloqueado)).isFalse();
		item(B, 5, "enviando", "2026-11-25T08:00:00");
		assertThat(como(B, portao::envioEmMassaBloqueado)).as("'enviando' é reserva: conta").isTrue();
	}

	// --- mudança de limite no meio do mês ---

	@Test
	void qa_o_limite_baixado_ou_subido_no_meio_do_mes_vale_na_hora_sem_cache() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 100)");
		usar(B, "2026-11-10T10:00:00", 30);
		assertThat(como(B, portao::custoEstourado)).isFalse();
		comoDono(B, "UPDATE limite_do_cliente SET custo_ia_mes_usd = 30 WHERE tenant_id = 2");
		assertThat(como(B, portao::custoEstourado)).as("baixou até o consumo").isTrue();
		comoDono(B, "UPDATE limite_do_cliente SET custo_ia_mes_usd = NULL WHERE tenant_id = 2");
		assertThat(como(B, portao::custoEstourado)).as("NULL = sem limite").isFalse();
		comoDono(B, "DELETE FROM limite_do_cliente WHERE tenant_id = 2");
		assertThat(como(B, limites::doCliente)).as("sem linha: padrões").isEqualTo(new Limites(200, new BigDecimal("20"), 50));
	}

	@Test
	void qa_o_aviso_de_80_do_limite_antigo_nao_repete_para_o_limite_novo_no_mesmo_mes() throws SQLException {
		// caracterização (não é CA): a chave (cliente, tipo, período, limiar) ignora o valor do limite, então um limite subido no meio do mês não
		// reavisa os 80% do limite novo
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		usar(B, "2026-11-10T10:00:00", 8);
		como(B, portao::custoEstourado);
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE limiar = 80")).isEqualTo(1);
		comoDono(B, "UPDATE limite_do_cliente SET custo_ia_mes_usd = 100 WHERE tenant_id = 2");
		usar(B, "2026-11-11T10:00:00", 75);
		como(B, portao::custoEstourado);
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE limiar = 80")).isEqualTo(1);
	}

	// --- isolamento ---

	@Test
	void qa_o_uso_o_envio_e_o_aviso_de_b_nunca_aparecem_para_a_nem_para_c() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd, mensagens_por_hora) VALUES (2, 1, 1)");
		comoDono(C, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd, mensagens_por_hora) VALUES (3, 1000, 1000)");
		usar(B, "2026-11-10T10:00:00", 5);
		enviou(B, "w1", "2026-11-25T09:30:00");
		assertThat(como(B, portao::custoEstourado)).isTrue();
		assertThat(como(B, portao::proativoBloqueado)).isTrue();
		for (long outro : new long[]{A, C}) {
			assertThat(como(outro, consumo::custoDoMes)).isEqualByComparingTo("0");
			assertThat(como(outro, consumo::mensagensNaUltimaHora)).isZero();
			assertThat(como(outro, portao::custoEstourado)).isFalse();
			assertThat(como(outro, portao::proativoBloqueado)).isFalse();
			assertThat(como(outro, () -> jdbc.sql("SELECT count(*) FROM aviso_de_limite").query(Long.class).single())).isZero();
		}
		assertThat(eventos.list).isNotEmpty().allSatisfy(e -> assertThat(e.getFormattedMessage()).contains("do cliente 2 ").doesNotContain("cliente 1 ")
				.doesNotContain("cliente 3 "));
		assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id <> 2")).isZero();
	}

	@Test
	void qa_registrar_fora_de_um_cliente_nao_grava_nem_loga_warn_e_nao_lanca() throws SQLException {
		boolean inseriu = ContextoDoCliente.global(() -> avisos.registrar(Tipo.CUSTO_IA_MES, "2026-11", 100, BigDecimal.ONE, BigDecimal.ONE));
		assertThat(inseriu).isFalse();
		assertThat(contar("SELECT count(*) FROM aviso_de_limite")).isZero();
		assertThat(warns()).isZero();
	}

	@Test
	void qa_a_aplicacao_nao_altera_nem_apaga_nem_trunca_o_limite_por_nenhum_caminho() throws SQLException {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 5)");
		assertThat(tentarComoApp(B, "TRUNCATE limite_do_cliente")).isEqualTo("42501");
		assertThat(tentarComoApp(B, "TRUNCATE aviso_de_limite")).isEqualTo("42501");
		assertThat(tentarComoApp(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 999) "
				+ "ON CONFLICT (tenant_id) DO UPDATE SET mensagens_por_hora = 999")).isEqualTo("42501");
		assertThat(tentarComoApp(B, "UPDATE limite_do_cliente SET mensagens_por_hora = NULL")).isEqualTo("42501");
		assertThat(tentarComoApp(B, "UPDATE limite_do_cliente SET mensagens_por_hora = NULL WHERE tenant_id = 1")).isEqualTo("42501");
		assertThat(tentarComoApp(B, "SELECT mensagens_por_hora FROM limite_do_cliente FOR UPDATE")).isEqualTo("42501");
		assertThat(
				tentarComoApp(B, "INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('custo_ia_mes', 'p', 80, 1, 1, now()) "
						+ "ON CONFLICT (tenant_id, tipo, periodo, limiar) DO UPDATE SET valor = 2"))
				.isEqualTo("42501");
		assertThat(tentarComoApp(B, "INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('invalido', 'p', 80, 1, 1, now())"))
				.as("CHECK do tipo").isEqualTo("23514");
		assertThat(
				tentarComoApp(B, "INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('custo_ia_mes', 'p', 90, 1, 1, now())"))
				.as("CHECK do limiar").isEqualTo("23514");
		assertThat(contar("SELECT mensagens_por_hora FROM limite_do_cliente WHERE tenant_id = 2")).isEqualTo(5);
	}

	@Test
	void qa_o_codigo_de_producao_nunca_escreve_em_limite_do_cliente() throws Exception {
		try (var arquivos = Files.walk(Path.of("src/main/java"))) {
			for (var arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String fonte = Files.readString(arquivo).toLowerCase();
				assertThat(fonte).as(arquivo.toString()).doesNotContain("insert into limite_do_cliente").doesNotContain("update limite_do_cliente")
						.doesNotContain("delete from limite_do_cliente");
			}
		}
	}

	// --- concorrência ---

	@Test
	void qa_varios_processos_no_mesmo_limiar_deixam_uma_linha_e_um_warn() throws Exception {
		int processos = 6;
		var pools = new ArrayList<HikariDataSource>();
		var executor = Executors.newFixedThreadPool(processos * 2);
		try {
			var avisadores = new ArrayList<AvisosDeLimite>();
			for (int i = 0; i < processos; i++) {
				var p = banco.poolSemClienteDaApp(RelogioDeTeste.ZONA);
				pools.add(p);
				avisadores.add(new AvisosDeLimite(JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(p, RelogioDeTeste.ZONA))), relogio));
			}
			var largada = new CountDownLatch(1);
			var futuros = new ArrayList<Future<Boolean>>();
			for (var quem : avisadores) {
				for (int k = 0; k < 2; k++) {
					futuros.add(executor.submit(() -> {
						largada.await();
						return ContextoDoCliente.executar(new IdDoCliente(B),
								() -> quem.registrar(Tipo.ENVIO_EM_MASSA_DIA, "2026-11-25", 100, new BigDecimal("2"), new BigDecimal("2")));
					}));
				}
			}
			largada.countDown();
			int inseriram = 0;
			for (var f : futuros) {
				if (f.get()) {
					inseriram++;
				}
			}
			assertThat(inseriram).isEqualTo(1);
			assertThat(contar("SELECT count(*) FROM aviso_de_limite")).isEqualTo(1);
			assertThat(warns()).isEqualTo(1);
		}
		finally {
			executor.shutdownNow();
			pools.forEach(HikariDataSource::close);
		}
	}

	@Test
	void qa_envios_concorrentes_no_limite_passam_no_maximo_um_por_envio_concorrente_e_depois_ninguem() throws Exception {
		int teto = 5;
		int concorrentes = 8;
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, " + teto + ")");
		var pools = new ArrayList<HikariDataSource>();
		var executor = Executors.newFixedThreadPool(concorrentes);
		try {
			var largada = new CountDownLatch(1);
			var seq = new AtomicInteger();
			var futuros = new ArrayList<Future<?>>();
			for (int i = 0; i < concorrentes; i++) {
				var p = banco.poolSemClienteDaApp(RelogioDeTeste.ZONA);
				pools.add(p);
				var j = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(p, RelogioDeTeste.ZONA)));
				var meuPortao = new PortaoDosLimites(new LimitesDoCliente(j, PropriedadesDosLimites.valoresDeSempre()), new ConsumoDoCliente(j, relogio),
						new AvisosDeLimite(j, relogio), PropriedadesDosLimites.valoresDeSempre(), relogio);
				futuros.add(executor.submit(() -> {
					largada.await();
					// cada thread tenta uma vez só: "um envio concorrente"
					ContextoDoCliente.executar(new IdDoCliente(B), () -> {
						if (!meuPortao.proativoBloqueado()) {
							j.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (201, ?, '2026-11-25T09:59:00')")
									.param("c" + seq.incrementAndGet()).update();
						}
						return null;
					});
					return null;
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				f.get();
			}
			// já havia 0 na janela: com 8 tentativas simultâneas e teto 5, o macio permite todas as 8 (5 + 3 concorrentes); nunca mais que as tentativas
			long gravadas = contar("SELECT count(*) FROM mensagem_enviada WHERE tenant_id = 2");
			assertThat(gravadas).isLessThanOrEqualTo(concorrentes);
			// depois da corrida, ninguém mais passa
			assertThat(como(B, portao::proativoBloqueado)).isEqualTo(gravadas >= teto);
		}
		finally {
			executor.shutdownNow();
			pools.forEach(HikariDataSource::close);
		}
	}

	@Test
	void qa_depois_de_atingir_o_teto_nenhuma_tentativa_passa_e_o_aviso_e_um_so() throws Exception {
		int teto = 3;
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, " + teto + ")");
		for (int i = 0; i < teto; i++) {
			enviou(B, "pre" + i, "2026-11-25T09:59:00");
		}
		var pools = new ArrayList<HikariDataSource>();
		var executor = Executors.newFixedThreadPool(8);
		try {
			var largada = new CountDownLatch(1);
			var passaram = new AtomicInteger();
			var futuros = new ArrayList<Future<?>>();
			for (int i = 0; i < 8; i++) {
				var p = banco.poolSemClienteDaApp(RelogioDeTeste.ZONA);
				pools.add(p);
				var j = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(p, RelogioDeTeste.ZONA)));
				var meuPortao = new PortaoDosLimites(new LimitesDoCliente(j, PropriedadesDosLimites.valoresDeSempre()), new ConsumoDoCliente(j, relogio),
						new AvisosDeLimite(j, relogio), PropriedadesDosLimites.valoresDeSempre(), relogio);
				futuros.add(executor.submit(() -> {
					largada.await();
					ContextoDoCliente.executar(new IdDoCliente(B), () -> {
						if (!meuPortao.proativoBloqueado()) {
							passaram.incrementAndGet();
						}
						return null;
					});
					return null;
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				f.get();
			}
			assertThat(passaram.get()).isZero();
			assertThat(contar("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2")).isEqualTo(1);
			assertThat(warns()).isEqualTo(1);
		}
		finally {
			executor.shutdownNow();
			pools.forEach(HikariDataSource::close);
		}
	}

	// --- fuso com horário de verão (o Brasil não tem hoje; a instalação pode ter outro fuso) ---

	private record Instalacao(HikariDataSource pool, ConsumoDoCliente consumo, PortaoDosLimites portao) {
	}

	private static Instalacao naZona(String zona, String instante) {
		var fuso = ZoneId.of(zona);
		var relogioDaZona = Clock.fixed(Instant.parse(instante), fuso);
		var p = banco.poolSemClienteDaApp(fuso);
		var j = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(p, fuso)));
		var props = PropriedadesDosLimites.valoresDeSempre();
		var c = new ConsumoDoCliente(j, relogioDaZona);
		return new Instalacao(p, c, new PortaoDosLimites(new LimitesDoCliente(j, props), c, new AvisosDeLimite(j, relogioDaZona), props, relogioDaZona));
	}

	private static void enviouEm(String instante, String id) {
		comoDono(B, "INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (201, '" + id + "', '" + instante + "')");
	}

	@Disabled("achado QA: ConsumoDoCliente.haUmaHora subtrai 1 h do LocalDateTime de parede, não do Instant: na volta do horário de verão a janela vira 2 h reais")
	@Test
	void qa_dst_na_volta_do_horario_de_verao_a_janela_de_uma_hora_e_de_uma_hora_real() {
		// 2026-11-01 em Nova York: 01:30 acontece duas vezes. Agora = 01:30 EST (06:30Z, a segunda vez). A mensagem das 05:10Z (01:10 EDT) tem 80 min:
		// fora da última hora real
		enviouEm("2026-11-01T05:10:00Z", "dst1");
		var inst = naZona("America/New_York", "2026-11-01T06:30:00Z");
		try {
			assertThat(ContextoDoCliente.executar(new IdDoCliente(B), inst.consumo()::mensagensNaUltimaHora))
					.as("a mensagem de 80 minutos atrás não está na última hora").isZero();
		}
		finally {
			inst.pool().close();
		}
	}

	@Disabled("achado QA: mesma causa (parede em vez de Instant): na ida do horário de verão a janela fica com 0 min e a mensagem de 45 min atrás não conta")
	@Test
	void qa_dst_na_ida_do_horario_de_verao_a_mensagem_de_45_minutos_atras_conta() {
		// 2026-03-08 em Nova York: 02:00 -> 03:00. Agora = 03:30 EDT (07:30Z). A mensagem das 06:45Z (01:45 EST) tem 45 min: está na última hora real
		enviouEm("2026-03-08T06:45:00Z", "dst2");
		var inst = naZona("America/New_York", "2026-03-08T07:30:00Z");
		try {
			assertThat(ContextoDoCliente.executar(new IdDoCliente(B), inst.consumo()::mensagensNaUltimaHora))
					.as("a mensagem de 45 minutos atrás está na última hora").isEqualTo(1);
		}
		finally {
			inst.pool().close();
		}
	}

	@Test
	void qa_dst_a_virada_do_mes_em_zona_com_verao_segue_o_dia_1_local() {
		comoDono(B, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)");
		comoDono(B, "INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'resposta', 10, '2026-10-31T23:30:00-04:00')");
		var outubro = naZona("America/New_York", "2026-11-01T03:00:00Z"); // 23:00 EDT de 31/10
		var novembro = naZona("America/New_York", "2026-11-01T05:00:00Z"); // 01:00 EDT de 1/11
		try {
			assertThat(ContextoDoCliente.executar(new IdDoCliente(B), outubro.portao()::custoEstourado)).isTrue();
			assertThat(ContextoDoCliente.executar(new IdDoCliente(B), novembro.portao()::custoEstourado)).isFalse();
		}
		finally {
			outubro.pool().close();
			novembro.pool().close();
		}
	}
}
