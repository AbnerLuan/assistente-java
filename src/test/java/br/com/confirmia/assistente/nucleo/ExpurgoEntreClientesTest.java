package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import ch.qos.logback.classic.Level;

/**
 * CAF3.10 e CAF3.13 (spec F3, F3a, D3 e D9), o expurgo diário (PESSOAL): com dados velhos em A (cliente da instalação), em B (ativo) e em um cliente
 * encerrado, uma volta apaga os dos três (o prazo de guarda vale para quem saiu); o {@code log_servidor}, global, é expurgado uma vez só; a falha do
 * cliente A não impede o expurgo de B nem o dos logs, e A é expurgado na volta seguinte.
 */
@Timeout(120)
class ExpurgoEntreClientesTest extends ExpurgoDiarioBase {

	private static final long B = 2;
	private static final long ENCERRADO = 3;

	@BeforeEach
	void semearOutrosClientes() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'B', 'ativo')");
		banco.semearComoDono(ENCERRADO, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'Encerrado', 'encerrado')");
		for (long cliente : new long[]{B, ENCERRADO}) {
			long n = 800 + cliente;
			banco.semearComoDono(cliente,
					"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + n + ", 'exp-" + cliente
							+ "', 'N', false, true, 'conectado', now())",
					"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (" + n + ", 'VELHO-" + cliente + "', '" + ha(400, SEGUNDOS) + "')",
					"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (" + n + ", 'NOVO-" + cliente + "', '" + ha(0, SEGUNDOS) + "')",
					"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (" + n + ", 'ENV-VELHO-" + cliente + "', NULL, '"
							+ ha(400, SEGUNDOS) + "')",
					"INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em, enviado_em, marcado_em) VALUES (" + cliente
							+ ", 'A', NULL, '" + ha(400, SEGUNDOS) + "', '" + ha(400, SEGUNDOS) + "', '" + ha(400, SEGUNDOS) + "')",
					"INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em, enviado_em, marcado_em) VALUES ('2025-0" + cliente
							+ "', 'G', NULL, '" + ha(500, SEGUNDOS) + "', '" + ha(500, SEGUNDOS) + "', '" + ha(500, SEGUNDOS) + "')");
		}
	}

	private String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private String restantes(String tabela, String coluna) {
		return doBanco("SELECT coalesce(string_agg(tenant_id || ':' || " + coluna + ", ',' ORDER BY tenant_id, " + coluna + "), '') FROM " + tabela);
	}

	@Test
	void caf3_10_o_expurgo_apaga_o_velho_dos_tres_clientes_e_o_log_global_uma_vez_so() {
		evento("VELHO-1", 400);
		evento("NOVO-1", 0);
		enviada("ENV-VELHO-1", 400);
		lembreteDaCentral(1, 400);
		revisaoDaCentral("2025-01", 500);
		logAntigo("log velho global 1", 400);
		logAntigo("log velho global 2", 400);

		ForaDoContexto.executar(expurgo::ciclo);

		assertThat(restantes("webhook_evento", "wa_msg_id")).as("só o novo de cada cliente").isEqualTo("1:NOVO-1,2:NOVO-2,3:NOVO-3");
		assertThat(doBanco("SELECT count(*) FROM mensagem_enviada")).isEqualTo("0");
		assertThat(doBanco("SELECT count(*) FROM central_lembrete")).isEqualTo("0");
		assertThat(doBanco("SELECT count(*) FROM central_revisao")).isEqualTo("0");
		assertThat(doBanco("SELECT count(*) FROM log_servidor WHERE mensagem LIKE 'log velho global%'")).isEqualTo("0");
		assertThat(mensagensDoLog(Level.INFO)).as("o expurgo dos logs roda uma vez, não uma por cliente")
				.filteredOn(m -> m.contains("registro(s) de log antigos apagados")).containsExactly("Expurgo: 2 registro(s) de log antigos apagados");
		for (long cliente : new long[]{1, B, ENCERRADO}) {
			assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 evento(s) do webhook e 1 envio(s) antigos apagados (cliente " + cliente + ")");
		}
		assertSemExpurgoDeLixo();
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_nao_impede_o_expurgo_de_b_nem_o_dos_logs_e_a_volta_seguinte_trata_a() {
		evento("VELHO-1", 400);
		logAntigo("log velho global", 400);
		PostgresDeTeste.gatilho("falha_expurgo_a", "BEFORE DELETE", "webhook_evento", "OLD.tenant_id = 1", "falha forçada no cliente 1");

		ForaDoContexto.executar(expurgo::ciclo);

		assertThat(restantes("webhook_evento", "wa_msg_id")).as("B e o encerrado foram tratados; A não").isEqualTo("1:VELHO-1,2:NOVO-2,3:NOVO-3");
		assertThat(doBanco("SELECT count(*) FROM log_servidor WHERE mensagem = 'log velho global'")).as("os logs também").isEqualTo("0");
		assertThat(mensagensDoLog(Level.ERROR)).contains("Falha no expurgo diário (cliente 1)");
		assertThat(eventos.list.stream().filter(ev -> ev.getThrowableProxy() != null)
				.map(ev -> ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(ev.getThrowableProxy())).toList())
				.as("a mensagem real do gatilho não vai para o log").isNotEmpty().noneMatch(t -> t.contains("falha forçada no cliente"));
		assertThat(mensagensDoLog(Level.ERROR)).noneMatch(m -> m.contains("(cliente 2)") || m.contains("(cliente 3)"));

		PostgresDeTeste.removerGatilho("falha_expurgo_a");
		ForaDoContexto.executar(expurgo::ciclo);
		assertThat(restantes("webhook_evento", "wa_msg_id")).as("sem a falha, A é tratado na volta seguinte").isEqualTo("2:NOVO-2,3:NOVO-3");
	}
}
