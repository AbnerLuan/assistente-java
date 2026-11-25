package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F2b (CAF2.17, D14): o expurgo diário roda no cliente da instalação. Com linhas velhas de A e de B, o ciclo apaga só as de A; as de B ficam
 * exatamente como estavam (a F3 percorre os clientes). O {@code log_servidor} é global e segue sendo expurgado.
 */
@Timeout(120)
class ExpurgoEntreClientesQaTest extends ExpurgoDiarioBase {

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (801, 'qa-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (801, 'VELHO-DE-B', '" + ha(400, SEGUNDOS) + "')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (801, 'ENV-VELHO-DE-B', NULL, '" + ha(400, SEGUNDOS)
						+ "')");
	}

	private String deB(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void caf2_17_qa_o_expurgo_apaga_o_velho_de_a_e_nao_toca_no_velho_de_b() {
		evento("VELHO-DE-A", 400);
		enviada("ENV-VELHO-DE-A", 400);
		logAntigo("log velho global", 400);
		var antesB = deB(
				"SELECT (SELECT count(*) FROM webhook_evento WHERE tenant_id = 2) || '/' || (SELECT count(*) FROM mensagem_enviada WHERE tenant_id = 2)");
		assertThat(antesB).isEqualTo("1/1");
		expurgo.ciclo();
		assertThat(ids("SELECT wa_msg_id FROM webhook_evento")).as("o do cliente da instalação sumiu").doesNotContain("VELHO-DE-A");
		assertThat(deB("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'VELHO-DE-A'")).isEqualTo("0");
		assertThat(deB("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'VELHO-DE-B' AND tenant_id = 2")).as("o de B continua").isEqualTo("1");
		assertThat(deB("SELECT count(*) FROM mensagem_enviada WHERE wa_msg_id = 'ENV-VELHO-DE-B' AND tenant_id = 2")).isEqualTo("1");
		assertThat(deB("SELECT count(*) FROM mensagem_enviada WHERE wa_msg_id = 'ENV-VELHO-DE-A'")).isEqualTo("0");
		assertThat(deB("SELECT count(*) FROM log_servidor WHERE mensagem = 'log velho global'")).as("o log é global e foi expurgado").isEqualTo("0");
		assertSemExpurgoDeLixo();
	}

	@Test
	void caf2_17_qa_o_ciclo_repetido_e_sem_dado_de_a_continua_sem_tocar_em_b() {
		expurgo.ciclo();
		expurgo.ciclo();
		assertThat(deB("SELECT count(*) FROM webhook_evento WHERE tenant_id = 2")).isEqualTo("1");
		assertThat(deB("SELECT count(*) FROM mensagem_enviada WHERE tenant_id = 2")).isEqualTo("1");
		assertSemExpurgoDeLixo();
	}
}
