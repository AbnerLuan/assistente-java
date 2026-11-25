package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF2.17 (spec F2, F2b, D14), o envio em massa: com um lote em andamento e vencido no cliente A (o da instalação) e outro no cliente B, as leituras
 * de uma volta do trabalhador (os lotes devidos, os itens reservados que vencem, os números desconectados) enxergam e tomam só o de A; o lote e os
 * itens de B ficam exatamente como estavam (o de B fica para a F3). O envio em si (um item) é coberto pelos testes do envio em massa.
 */
@Timeout(240)
class TarefasDoEnvioEntreClientesTest extends BaseDoEnvioEmMassa {

	private static final long NUMERO_DE_B = 201;
	private static final String ANTIGO = "2020-01-01T00:00:00";

	private long loteDeB;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'desconectado', now())",
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "proximo_envio_em, login, aceite_em, criado_em, atualizado_em) VALUES (201, 'lote-de-b', " + NUMERO_DE_B
						+ ", 't', 30, 200, '00:00', '23:59', 'em_andamento', '" + ANTIGO + "', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (201, 0, '5511900000001', "
						+ "'5511900000001@s.whatsapp.net', 'pendente', null, now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (201, 1, '5511900000002', "
						+ "'5511900000002@s.whatsapp.net', 'enviando', '" + ANTIGO + "', now())");
		loteDeB = 201;
	}

	private String fotografiaDeB() {
		var saida = new StringBuilder();
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			for (String tabela : List.of("numero", "atendimento_envio_lote", "atendimento_envio_item", "mensagem_enviada")) {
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
	void caf2_17_uma_volta_do_envio_em_massa_toma_so_o_lote_de_a_e_nao_toca_no_de_b() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		long loteDeA = inserirLote(numA, "em_andamento", null, List.of(tel(1), tel(2)), "pendente", null, ANTIGO, null);
		inserirLote(numA, "em_andamento", null, List.of(tel(3)), "enviando", ANTIGO, ANTIGO, null);
		var antes = fotografiaDeB();

		trabalhador.recuperarVencidos();
		trabalhador.pausarDesconectados();
		assertThat(trabalhador.devidos()).as("só o lote de A (o de B é devido e fica para a F3)").contains(loteDeA).doesNotContain(loteDeB);

		assertThat(fotografiaDeB()).as("nada de B foi lido nem alterado").isEqualTo(antes);
		assertThat(estadoDoLote(loteDeA)).isEqualTo("em_andamento");
	}
}
