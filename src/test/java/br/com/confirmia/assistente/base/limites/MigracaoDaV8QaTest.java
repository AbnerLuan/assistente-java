package br.com.confirmia.assistente.base.limites;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.cliente.ClienteNaConexao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente.Limites;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * QA da F3b, CAF3.15 e CAF3.22: simula o banco real de produção (V1 a V7 aplicadas, com dados do cliente 1 e muito consumo) e aplica só a V8. O cliente 1
 * tem de sair da migração sem limite, sem aviso, sem bloqueio; um cliente criado antes da V8 cai nos padrões (e nunca herda a linha do 1).
 */
class MigracaoDaV8QaTest {

	private static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");

	private static long contar(String consulta, javax.sql.DataSource fonte) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	@Test
	void caf3_15_qa_v8_sobre_um_banco_na_v7_com_dados_cria_a_linha_do_cliente_1_sem_limite() throws Exception {
		var banco = PostgresDeTeste.migradoNaV3();
		assertThat(SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "7")).isPositive();
		// dados de produção antes da V8: o cliente 1 e muito consumo, e um cliente 2 criado antes
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doClienteAteAV10(1));
		banco.semearComoDono(1,
				"INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) SELECT 'j', 'm', 'resposta', 500, '2026-11-20 10:00:00' FROM generate_series(1, 20)",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) SELECT 101, 'g' || i, '2026-11-25 09:30:00' FROM generate_series(1, 2000) i",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, estado, reservado_em, atualizado_em) "
						+ "SELECT 101, 1000 + i, 't' || i, 'enviado', '2026-11-25 08:00:00', '2026-11-25 08:00:00' FROM generate_series(1, 2000) i");
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		assertThat(contar("SELECT count(*) FROM pg_tables WHERE tablename IN ('limite_do_cliente', 'aviso_de_limite')", banco.comoSuperusuario())).isZero();

		assertThat(SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "8")).as("só a V8").isEqualTo(1);
		assertThat(SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "8")).as("idempotente").isZero();

		var superusuario = banco.comoSuperusuario();
		assertThat(contar("SELECT count(*) FROM limite_do_cliente", superusuario)).as("só a linha do cliente 1").isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM limite_do_cliente WHERE tenant_id = 1 AND mensagens_por_hora IS NULL AND custo_ia_mes_usd IS NULL "
				+ "AND envio_em_massa_por_dia IS NULL", superusuario)).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM aviso_de_limite", superusuario)).isZero();
		// os dados anteriores seguem lá, inteiros
		assertThat(contar("SELECT count(*) FROM uso WHERE tenant_id = 1", superusuario)).isGreaterThanOrEqualTo(20);
		assertThat(contar("SELECT count(*) FROM mensagem_enviada WHERE tenant_id = 1", superusuario)).isGreaterThanOrEqualTo(2000);

		var pool = banco.poolSemClienteDaApp(ZONA);
		try {
			var relogio = Clock.fixed(Instant.parse("2026-11-25T13:00:00Z"), ZONA);
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZONA)));
			var props = PropriedadesDosLimites.valoresDeSempre();
			var limites = new LimitesDoCliente(jdbc, props);
			var consumo = new ConsumoDoCliente(jdbc, relogio);
			var portao = new PortaoDosLimites(limites, consumo, new AvisosDeLimite(jdbc, relogio), props, relogio);

			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), limites::doCliente)).isEqualTo(new Limites(null, null, null));
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), consumo::custoDoMes)).isGreaterThan(new java.math.BigDecimal("9999"));
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), consumo::mensagensNaUltimaHora)).isGreaterThanOrEqualTo(2000);
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), consumo::envioEmMassaHoje)).isGreaterThanOrEqualTo(2000);
			// nada bloqueia, nada é adiado, nada avisa
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), portao::custoEstourado)).isFalse();
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), portao::proativoBloqueado)).isFalse();
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), portao::envioEmMassaBloqueado)).isFalse();
			assertThat(ContextoDoCliente.executar(new IdDoCliente(1), portao::proativoLiberadoEm)).isEmpty();
			assertThat(contar("SELECT count(*) FROM aviso_de_limite", superusuario)).as("nenhum aviso para o cliente 1").isZero();

			// o cliente 2, criado antes da V8, não ganhou linha nem herda a do 1: cai nos padrões
			assertThat(ContextoDoCliente.executar(new IdDoCliente(2), limites::doCliente)).isEqualTo(new Limites(200, new java.math.BigDecimal("20"), 50));
		}
		finally {
			pool.close();
		}
	}

	@Test
	void caf3_15_qa_a_v8_aplicada_a_dois_bancos_independentes_deixa_o_mesmo_resultado() throws Exception {
		// "nos dois bancos" (PESSOAL e ATENDIMENTO): o mesmo script, aplicado em dois bancos, dá a mesma linha do cliente 1
		for (int i = 0; i < 2; i++) {
			var banco = PostgresDeTeste.migradoNaV3();
			SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
			assertThat(contar("SELECT count(*) FROM limite_do_cliente WHERE tenant_id = 1 AND mensagens_por_hora IS NULL AND custo_ia_mes_usd IS NULL "
					+ "AND envio_em_massa_por_dia IS NULL", banco.comoSuperusuario())).isEqualTo(1);
			assertThat(contar("SELECT count(*) FROM limite_do_cliente", banco.comoSuperusuario())).isEqualTo(1);
		}
	}
}
