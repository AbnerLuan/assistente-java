package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAG1.10 (b): com a função {@code agenda} desligada para o cliente (chave geral ligada) ou com a chave geral desligada, uma mensagem processada pelo caminho do atendimento (do webhook à
 * resposta, com a IA simulada) não lê nenhuma tabela {@code agenda_*} ({@code seq_scan + idx_scan} de {@code pg_stat_user_tables} não muda) e o pedido à IA é o do golden de hoje
 * (o mesmo oráculo do {@code NuvemTest}). Controle: a mesma medição sobe quando a tabela é lida.
 */
@Timeout(300)
abstract class BaseDoAtendimentoSemAgenda extends BaseDaNuvem {

	@Autowired
	MotorDeHorarios motor;
	@Autowired
	PortaoDaAgenda portao;

	private static final String LEITURAS = "SELECT relname, seq_scan + COALESCE(idx_scan, 0) AS leituras FROM pg_stat_user_tables WHERE relname LIKE 'agenda%' ORDER BY relname";

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	/** Com a função ligada no banco para o cliente (a chave geral desligada continua vencendo). */
	protected static void ligarAFuncaoNoBanco() {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, limite, motivo, feito_por, feito_em) VALUES (1, 'agenda', true, NULL, 'teste', 1, now())");
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void semearAgenda() {
		PostgresDeTeste.compartilhado().semearComoDono(1,
				"INSERT INTO agenda (id, nome, fuso, expediente_json, ativa, criado_em, atualizado_em) VALUES (1, 'A', 'America/Sao_Paulo', "
						+ "'{\"seg\":[[\"09:00\",\"18:00\"]]}', true, now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (1, 1, 'profissional', 'Carla')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (1, 1, 'Corte', 60)");
	}

	/**
	 * As leituras acumuladas de cada tabela agenda_*, lidas de uma conexão nova e sem retrato antigo. Uma conexão do pool ociosa só solta as estatísticas pendentes depois de 10 s
	 * (PGSTAT_IDLE_INTERVAL do PostgreSQL): é o tempo que se espera antes de ler.
	 */
	private static Map<String, Long> leituras() {
		try {
			Thread.sleep(10_500);
			try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
				s.execute("SELECT pg_stat_clear_snapshot()");
				var saida = new LinkedHashMap<String, Long>();
				try (var rs = s.executeQuery(LEITURAS)) {
					while (rs.next()) {
						saida.put(rs.getString(1), rs.getLong(2));
					}
				}
				return saida;
			}
		}
		catch (SQLException | InterruptedException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Uma leitura da tabela agenda pela aplicação como o cliente 1, pedindo que as estatísticas saiam no fim da transação. */
	private static void lerAAgendaComoAAplicacao() {
		try (Connection c = PostgresDeTeste.compartilhado().comoAppDoCliente(1).getConnection(); var s = c.createStatement()) {
			c.setAutoCommit(false);
			s.execute("SELECT count(*) FROM agenda");
			s.execute("SELECT pg_stat_force_next_flush()");
			c.commit();
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cag1_10_a_mensagem_nao_le_a_agenda_e_o_pedido_a_ia_e_o_do_golden() {
		semearAgenda();
		JsonNode caso = Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		var antes = leituras();
		assertThat(antes).as("as treze tabelas agenda* aparecem na medição (V44 e V48)").hasSize(13);

		cicloCom("oi, quero ver meu pedido");

		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		assertThat(Oraculo12b.JSON.writeValueAsString(pedidos.getFirst().json())).as("o pedido à IA é o do golden")
				.isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
		assertThat(pedidos.getFirst().texto()).doesNotContain("agenda");
		assertThat(pedidos().getFirst().get("agenda_json")).as("CAG4.1: agenda_json nulo").isNull();
		assertThat(leituras()).as("nenhuma tabela agenda_* foi lida").isEqualTo(antes);

		// controle: a mesma medição enxerga uma leitura
		lerAAgendaComoAAplicacao();
		assertThat(leituras().get("agenda")).as("o controle sobe").isGreaterThan(antes.get("agenda"));

		if (portao.chaveLigada()) {
			// controle do motor: com o portão aberto (chave e função), a consulta lê as tabelas da agenda, e a medição pela conexão do pool o enxerga
			ligarAFuncaoNoBanco();
			var antesDoMotor = leituras();
			motor.horariosLivres(new ConsultaDeHorarios(1, 1, relogio.instant(), relogio.instant().plus(java.time.Duration.ofDays(7)), null, null, 3));
			var depoisDoMotor = leituras();
			assertThat(depoisDoMotor.get("agenda_servico")).as("o motor leu o serviço").isGreaterThan(antesDoMotor.get("agenda_servico"));
			assertThat(depoisDoMotor.get("agenda_recurso")).as("o motor leu os recursos").isGreaterThan(antesDoMotor.get("agenda_recurso"));
		}
	}
}
