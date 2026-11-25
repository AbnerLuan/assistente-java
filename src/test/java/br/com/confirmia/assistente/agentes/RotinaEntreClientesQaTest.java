package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF3.8 (spec F3, F3a, D4; era o CAF2.17 da F2b): a rotina da Central fica no cliente da instalação, de propósito, e continua provando que o de B fica intacto. O laço REAL da {@code RotinaDaCentral} (thread própria, sem o cliente do teste) roda no cliente da instalação. O cliente B
 * tem uma reserva de lembrete e uma de revisão com a mesma chave natural da Central (pendência 7 / competência 2026-09) e pendentes: a volta reserva
 * e envia só para A (a chave é por cliente), e a linha de B segue idêntica.
 */
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(300)
class RotinaEntreClientesQaTest extends BaseDaRotinaViva {

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (901, 'qa-central-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (901, 901, '5500000000077@s.whatsapp.net', 'individual', now())",
				"INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em, enviado_em, marcado_em) VALUES (7, '" + LEMB_RESERVA
						+ "', 901, '2026-01-01T00:00:00', NULL, '2026-01-01T00:00:00')",
				"INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em, enviado_em, marcado_em) VALUES ('2026-09', '" + GERADA
						+ "', 901, '2026-01-01T00:00:00', NULL, '2026-01-01T00:00:00')");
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
	void caf2_17_qa_o_laco_real_da_rotina_trata_so_o_cliente_da_instalacao_e_deixa_a_linha_de_b_identica() {
		var antes = deB(
				"SELECT coalesce(string_agg(to_jsonb(l)::text, '|' ORDER BY to_jsonb(l)::text), '') FROM (SELECT * FROM central_lembrete WHERE tenant_id = 2) l")
				+ deB("SELECT coalesce(string_agg(to_jsonb(r)::text, '|' ORDER BY to_jsonb(r)::text), '') FROM (SELECT * FROM central_revisao WHERE tenant_id = 2) r");
		falsa.pendentes.add(rev());
		falsa.lembretes.add(item());
		rotina.start();
		aguardar(() -> textos().size() == 2, 30);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)", TEXTO_REV);
		// a reserva de A nasceu mesmo com a mesma chave natural em B (chave por cliente)
		assertThat(deB("SELECT count(*) FROM central_lembrete WHERE tenant_id = 1 AND pendencia_id = 7")).isEqualTo("1");
		assertThat(deB("SELECT count(*) FROM central_revisao WHERE tenant_id = 1 AND competencia = '2026-09'")).isEqualTo("1");
		rotina.stop();
		var depois = deB(
				"SELECT coalesce(string_agg(to_jsonb(l)::text, '|' ORDER BY to_jsonb(l)::text), '') FROM (SELECT * FROM central_lembrete WHERE tenant_id = 2) l")
				+ deB("SELECT coalesce(string_agg(to_jsonb(r)::text, '|' ORDER BY to_jsonb(r)::text), '') FROM (SELECT * FROM central_revisao WHERE tenant_id = 2) r");
		assertThat(depois).as("B intacto").isEqualTo(antes);
		assertThat(deB("SELECT count(*) FROM mensagem_enviada WHERE tenant_id = 2")).isEqualTo("0");
		assertThat(log.tem("ERROR", "Falha ao verificar")).as("nenhuma falha de contexto").isFalse();
	}
}
