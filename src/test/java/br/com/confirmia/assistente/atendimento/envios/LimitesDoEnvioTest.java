package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF3.19 e CAF3.20 (spec F3, F3b, D14) no envio em massa: o cliente B no teto de mensagens por hora tem o lote adiado até a vaga da janela móvel, e no
 * teto de envio em massa do dia, até a próxima abertura da janela, com o aviso gravado; o cliente da instalação (A), sem limite, segue enviando na
 * mesma volta.
 */
@Timeout(240)
class LimitesDoEnvioTest extends BaseDoEnvioEmMassa {

	private static final long NUMERO_DE_B = 201;
	private static final String ANTIGO = "2020-01-01T00:00:00";
	private static final String TEL_B1 = "5511900000071";

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "proximo_envio_em, login, aceite_em, criado_em, atualizado_em) VALUES (201, 'lote-de-b', " + NUMERO_DE_B
						+ ", 't', 30, 200, '00:00', '23:59', 'em_andamento', '" + ANTIGO + "', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (201, 0, '" + TEL_B1 + "', '"
						+ TEL_B1 + "@s.whatsapp.net', 'pendente', null, now())");
		evo.instancia("atend-cliente-b", "open", "5500000000031@s.whatsapp.net");
		liberarEnvioEmMassa(2);
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
	}

	private void limiteDeB(String colunas, String valores) {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (tenant_id, " + colunas + ") VALUES (2, " + valores + ")");
	}

	private String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private int cicloSemCliente() {
		return ForaDoContexto.chamar(this::ciclo);
	}

	@Test
	void caf3_19_b_no_teto_de_mensagens_por_hora_adia_o_lote_ate_a_vaga_e_a_nao_e_afetado() {
		limiteDeB("mensagens_por_hora", "3");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'x1', '2026-10-16T13:50:00')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'x2', '2026-10-16T14:00:00')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'x3', '2026-10-16T14:10:00')");
		long loteDeA = inserirLote(numA, "em_andamento", null, List.of(tel(1)), "pendente", null, ANTIGO, null);
		assertThat(cicloSemCliente()).as("só o lote de A está devido").isEqualTo(1);
		assertThat(enviados()).containsExactly(tel(1));
		assertThat(estados(loteDeA)).containsExactly("enviado");
		assertThat(doBanco("SELECT estado || ' ' || to_char(proximo_envio_em, 'YYYY-MM-DD\"T\"HH24:MI:SS') FROM atendimento_envio_lote WHERE id = 201"))
				.as("adiado até a 1ª sair da janela")
				.startsWith("em_andamento 2026-10-16T14:50:01");
		assertThat(doBanco(
				"SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'mensagens_por_hora' AND periodo = '2026-10-16T14' AND limiar = 100"))
				.isEqualTo("1");
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isEqualTo("0");
		// a janela abre: B sai
		relogio.avancar(java.time.Duration.ofMinutes(21));
		assertThat(cicloSemCliente()).isEqualTo(1);
		assertThat(enviados()).contains(TEL_B1);
	}

	@Test
	void caf3_20_b_no_teto_de_envio_em_massa_do_dia_adia_o_lote_para_a_proxima_abertura_e_grava_o_aviso() {
		limiteDeB("envio_em_massa_por_dia", "2");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "login, aceite_em, criado_em, atualizado_em) VALUES (202, 'lote-de-b-antigo', " + NUMERO_DE_B
						+ ", 't', 30, 200, '00:00', '23:59', 'pausado', 'master', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (202, 0, '5511900000081', "
						+ "'5511900000081@s.whatsapp.net', 'enviado', '2026-10-16T09:00:00', now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES (202, 1, '5511900000082', "
						+ "'5511900000082@s.whatsapp.net', 'incerto', '2026-10-16T09:05:00', now())");
		assertThat(cicloSemCliente()).isZero();
		assertThat(enviados()).doesNotContain(TEL_B1);
		assertThat(doBanco("SELECT estado FROM atendimento_envio_lote WHERE id = 201")).isEqualTo("em_andamento");
		assertThat(doBanco("SELECT proximo_envio_em >= '2026-10-17T00:00:00' FROM atendimento_envio_lote WHERE id = 201")).as("próxima abertura, amanhã")
				.isEqualTo("t");
		assertThat(
				doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'envio_em_massa_dia' AND periodo = '2026-10-16' AND limiar = 100"))
				.isEqualTo("1");
	}

	@Test
	void caf3_22_o_cliente_da_instalacao_sem_limite_envia_e_nenhum_aviso_e_gravado() {
		inserirLote(numA, "em_andamento", null, List.of(tel(1)), "pendente", null, ANTIGO, null);
		cicloSemCliente();
		assertThat(enviados()).contains(tel(1));
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isEqualTo("0");
	}
}
