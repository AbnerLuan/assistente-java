package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF2.17 (spec F2, F2b, D14), as tarefas do ATENDIMENTO: com trabalho vencido no cliente A (o da instalação) e no cliente B, uma volta de cada laço
 * trata só o de A, e nada de B é lido nem alterado (o de B fica para a F3, que percorre os clientes). A volta roda como o laço de produção a roda:
 * no cliente da instalação. A fotografia das tabelas de B antes e depois é igual.
 */
@Timeout(240)
class TarefasEntreClientesTest extends BaseDoAgendador {

	private static final String ANTIGO = "2020-01-01T00:00:00";
	private static final long NUMERO_DE_B = 201;
	private static final long CONVERSA_DE_B = 201;
	private static final long CONVERSA_HUMANA_DE_B = 202;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, grupo_interno_jid, alerta_sem_resposta_min, atualizado_em) VALUES (" + NUMERO_DE_B
						+ ", 'ia_primeiro', '" + GRUPO_INTERNO + "', 10, now())",
				// uma resposta vencida (com a mensagem do cliente)
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + CONVERSA_DE_B
						+ ", "
						+ NUMERO_DE_B + ", '" + CLI + "', 'B', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, responder_em, atualizado_em) VALUES (" + CONVERSA_DE_B + ", 'ia', '" + ANTIGO
						+ "', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + CONVERSA_DE_B + ", '" + CLI + "', 'user', 'oi de B', '"
						+ ANTIGO + "')",
				// uma conversa esperando o atendente há muito tempo (o realerta vence)
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES ("
						+ CONVERSA_HUMANA_DE_B
						+ ", " + NUMERO_DE_B + ", '" + CLI2 + "', 'B2', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, aguardando_humano_desde, alertas_enviados, motivo_transferencia, atualizado_em) VALUES ("
						+ CONVERSA_HUMANA_DE_B + ", 'humano', '" + ANTIGO + "', 0, 'cliente de B', now())");
	}

	private String fotografiaDeB() {
		var saida = new StringBuilder();
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			for (String tabela : java.util.List.of("numero", "atendimento_config", "conversa", "atendimento_conversa", "mensagem", "atendimento_pedido",
					"atendimento_evento", "atendimento_envio_lote", "atendimento_envio_item", "mensagem_enviada")) {
				try (var rs = s.executeQuery("SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text), '[]'::jsonb)::text FROM " + tabela
						+ " t WHERE tenant_id = 2")) {
					rs.next();
					saida.append(tabela).append('=').append(rs.getString(1)).append('\n');
				}
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
		return saida.toString();
	}

	@Test
	void caf2_17_o_agendador_trata_a_resposta_vencida_de_a_e_nao_toca_na_de_b() {
		ligarSombra();
		cliente("oi de A");
		vencer();
		var antes = fotografiaDeB();
		assertThat(rodarAgendador()).as("só a conversa de A").isEqualTo(1);
		assertThat(empresa.conversas()).containsExactly(conversaId(numA, CLI));
		assertThat(contar("atendimento_pedido", "conversa_id = " + conversaId(numA, CLI))).isEqualTo(1);
		assertThat(fotografiaDeB()).as("nada de B foi lido nem alterado").isEqualTo(antes);
		assertThat(linhaB("SELECT responder_em IS NOT NULL FROM atendimento_conversa WHERE conversa_id = " + CONVERSA_DE_B))
				.as("a resposta de B segue vencida, para a F3").isEqualTo("t");
	}

	@Test
	void caf2_17_o_realerta_sai_so_para_a_conversa_de_a() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "quero falar com um atendente", agora());
		semearEvento(c, "transferencia", "ia", "humano", "ia", "{}", agora());
		aguardando(c, ANTIGO, "cliente de A", 0);
		var antes = fotografiaDeB();
		assertThat(realertas.realertar()).as("um realerta, o de A").isEqualTo(1);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
		assertThat(fotografiaDeB()).as("nada de B foi lido nem alterado").isEqualTo(antes);
		assertThat(linhaB("SELECT alertas_enviados FROM atendimento_conversa WHERE conversa_id = " + CONVERSA_HUMANA_DE_B)).isEqualTo("0");
	}

	@Test
	void caf2_17_a_retencao_apaga_so_o_que_e_de_a() {
		var agora = LocalDateTime.of(2026, 10, 16, 14, 30);
		relogio.definir(agora);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "velha de A", ANTIGO);
		var antes = fotografiaDeB();
		assertThat(retencao.expurgar(agora).get("mensagens")).isEqualTo(1L);
		assertThat(contar("mensagem", "conversa_id = " + c)).isZero();
		assertThat(fotografiaDeB()).as("a mensagem velha de B continua lá").isEqualTo(antes);
		assertThat(linhaB("SELECT count(*) FROM mensagem WHERE conversa_id = " + CONVERSA_DE_B)).isEqualTo("1");
	}

	private String linhaB(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
