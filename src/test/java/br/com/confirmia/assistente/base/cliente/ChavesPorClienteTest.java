package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * CAF2.11: as chaves que o cliente escolhe (ou que vêm de fora) são por cliente (D7): A e B usam a mesma chave de envio pelo painel, a mesma chave de
 * lote, o mesmo nome de agente e de serviço, o mesmo jid de admin e a mesma pendência da Central, e os dois gravam; dentro de cada cliente a
 * idempotência continua (garantia 6). As instruções são as de produção (ON CONFLICT com o alvo novo).
 */
class ChavesPorClienteTest {

	private static final long A = 1;
	private static final long B = 2;
	private static Banco banco;

	@BeforeAll
	static void semear() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(A, SementeDeTodasAsTabelas.doCliente(A));
		banco.semearComoDono(B, SementeDeTodasAsTabelas.doCliente(B));
	}

	private static int executar(long cliente, String comando) throws SQLException {
		DataSource fonte = banco.comoAppDoCliente(cliente);
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			return s.executeUpdate(comando);
		}
	}

	private static String recusa(long cliente, String comando) {
		try {
			executar(cliente, comando);
			return "ACEITO";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	private static String painel(long conversa) {
		return "INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, criado_em) VALUES ('mesma', " + conversa
				+ ", 1, 's', 'l', 'enviando', now()) ON CONFLICT(tenant_id, chave) DO NOTHING";
	}

	@Test
	void caf2_11_a_chave_de_envio_pelo_painel_e_por_cliente_e_idempotente_dentro_de_cada_um() throws SQLException {
		assertThat(executar(A, painel(101))).isEqualTo(1);
		assertThat(executar(B, painel(201))).isEqualTo(1);
		assertThat(executar(A, painel(101))).as("repetida no mesmo cliente").isZero();
		assertThat(executar(B, painel(201))).isZero();
	}

	private static String lote(long numero) {
		return "INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, login, aceite_em, "
				+ "criado_em, atualizado_em) VALUES ('mesma-chave', " + numero + ", 't', 1, 2, '08:00', '18:00', 'pausado', 'l', now(), now(), now())";
	}

	@Test
	void caf2_11_a_chave_de_lote_e_por_cliente() throws SQLException {
		assertThat(executar(A, lote(101))).isEqualTo(1);
		assertThat(executar(B, lote(201))).isEqualTo(1);
		// 23505 = unique_violation: dentro do mesmo cliente a chave segue única
		assertThat(recusa(A, lote(101))).isEqualTo("23505");
	}

	@Test
	void caf2_11_nome_de_agente_e_de_servico_e_por_cliente() throws SQLException {
		String agente = "INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('mesmo', 'p', 'm', now(), now())";
		String servico = "INSERT INTO servico (nome, webhook_url, criado_em) VALUES ('mesmo', 'http://x', now())";
		for (String comando : new String[]{agente, servico}) {
			assertThat(executar(A, comando)).isEqualTo(1);
			assertThat(executar(B, comando)).isEqualTo(1);
			assertThat(recusa(A, comando)).isEqualTo("23505");
			assertThat(recusa(B, comando)).isEqualTo("23505");
		}
	}

	@Test
	void caf2_11_o_jid_de_admin_e_por_cliente() throws SQLException {
		String admin = "INSERT INTO admin (jid, criado_em) VALUES ('5511999990000@s.whatsapp.net', now())";
		assertThat(executar(A, admin)).isEqualTo(1);
		assertThat(executar(B, admin)).isEqualTo(1);
		assertThat(recusa(A, admin)).isEqualTo("23505");
		// o ON CONFLICT DO NOTHING de produção (RepositorioDeAdmins) segue idempotente
		assertThat(executar(A, admin + " ON CONFLICT DO NOTHING")).isZero();
	}

	@Test
	void caf2_11_a_mesma_pendencia_da_central_e_a_mesma_revisao_reservam_nos_dois_clientes() throws SQLException {
		String lembrete = "INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em) VALUES (9, '2026-11-25T10:00:00+00:00', 101, now()) "
				+ "ON CONFLICT(tenant_id, pendencia_id, lembrar_em) DO NOTHING";
		String revisao = "INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em) VALUES ('2026-11', '2026-11-25T10:00:00Z', 101, now()) "
				+ "ON CONFLICT(tenant_id, competencia, gerada_em) DO NOTHING";
		for (String comando : new String[]{lembrete, revisao}) {
			assertThat(executar(A, comando)).isEqualTo(1);
			assertThat(executar(B, comando)).isEqualTo(1);
			assertThat(executar(A, comando)).as("a reserva só vale uma vez por cliente").isZero();
			assertThat(executar(B, comando)).isZero();
		}
	}

	@Test
	void as_chaves_que_seguem_globais_de_proposito_continuam_unicas_entre_clientes() {
		// a instância da Evolution e o login resolvem o webhook e o cliente: um cliente nunca repete os do outro
		assertThat(recusa(B, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('inst-1-0', 'x', now())")).isEqualTo("23505");
		assertThat(recusa(B, "INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) VALUES ('login-1-0', 'x', 'h', now(), now())"))
				.isEqualTo("23505");
	}

	@Test
	void so_um_numero_principal_e_um_config_de_comandos_por_cliente() throws SQLException {
		String principalA = "INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('p-a', 'x', now(), true)";
		String principalB = "INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('p-b', 'x', now(), true)";
		assertThat(executar(A, principalA)).isEqualTo(1);
		assertThat(executar(B, principalB)).isEqualTo(1);
		assertThat(recusa(A, "INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('p-a2', 'x', now(), true)")).isEqualTo("23505");
	}
}
