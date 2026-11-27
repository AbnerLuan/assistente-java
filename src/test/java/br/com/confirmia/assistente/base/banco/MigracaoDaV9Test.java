package br.com.confirmia.assistente.base.banco;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * QA da F3c (spec F3, CAF3.34 e CAF3.35): a V9 roda sobre um banco com dados na V7 (a V8 é da F3b, que não está nesta branch); as linhas antigas de
 * {@code webhook_evento} viram {@code tratado}; duplicata de (cliente, conversa, papel, wa_msg_id) em {@code mensagem} faz a V9 falhar com a
 * contagem, sem apagar nada e sem vazar conteúdo; e a imagem anterior (label 7 ou 8) segue certa sobre o banco já na V9.
 */
class MigracaoDaV9Test {

	private static final String SENTINELA_ID = "WA-SENTINELA-DO-QA";
	private static final String SENTINELA_TEXTO = "TEXTO-SENTINELA-DO-QA";

	/** Um banco com as migrações até a V7 (o que a F3a deixa) e a semente do cliente 1: a V9 é a próxima. */
	private static PostgresDeTeste.Banco naV7ComDados() {
		var banco = PostgresDeTeste.migradoNaV3();
		assertThat(SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "8")).as("V4 a V8").isEqualTo(5);
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doClienteAteAV10(1));
		return banco;
	}

	private static int aplicarV9(PostgresDeTeste.Banco banco) {
		return SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "9");
	}

	private static String mensagem(long conversa, String papel, String waMsgId) {
		return "INSERT INTO mensagem (conversa_id, jid, papel, conteudo, wa_msg_id) VALUES (" + conversa + ", 'j', '" + papel + "', '" + SENTINELA_TEXTO
				+ "', " + (waMsgId == null ? "NULL" : "'" + waMsgId + "'") + ")";
	}

	private static long numero(PostgresDeTeste.Banco banco, String sql) {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static long cliente2(PostgresDeTeste.Banco banco) {
		// pela sequência (como a F4 criará): o id sai 2 e o last_value da sequência o acompanha
		long id = numero(banco, "INSERT INTO cliente (nome) VALUES ('B') RETURNING id");
		banco.semearComoDono(id, SementeDeTodasAsTabelas.doClienteAteAV10(id));
		return id;
	}

	@Test
	void caf3_34_sem_duplicata_cria_o_indice_e_as_linhas_antigas_ficam_tratado_sem_perder_nada() {
		var banco = naV7ComDados();
		long eventosAntes = numero(banco, "SELECT count(*) FROM webhook_evento");
		long mensagensAntes = numero(banco, "SELECT count(*) FROM mensagem");
		banco.semearComoDono(1, mensagem(101, "user", "WA-A"), mensagem(101, "atendente", "WA-A"), mensagem(101, "assistant", "WA-A"),
				mensagem(101, "assistant", "WA-A"), mensagem(101, "user", null), mensagem(101, "user", null),
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (101, 'EV-ANTIGO', now() - interval '3 days')");
		assertThat(numero(banco, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'webhook_evento' AND column_name = 'estado'")).isZero();

		assertThat(aplicarV9(banco)).as("só a V9").isEqualTo(1);

		assertThat(numero(banco, "SELECT count(*) FROM webhook_evento")).isEqualTo(eventosAntes + 1);
		assertThat(numero(banco, "SELECT count(*) FROM mensagem")).isEqualTo(mensagensAntes + 6);
		assertThat(numero(banco, "SELECT count(*) FROM webhook_evento WHERE estado = 'tratado' AND corpo IS NULL AND tentativas = 0 AND tentativa_em IS NULL"))
				.as("toda linha antiga ficou tratado").isEqualTo(eventosAntes + 1);
		assertThat(numero(banco, "SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_mensagem_wa_msg_id'")).isEqualTo(1);
		assertThat(numero(banco, "SELECT count(*) FROM pg_indexes WHERE indexname = 'ix_webhook_evento_pendente'")).isEqualTo(1);
		assertThat(numero(banco, "SELECT count(*) FROM pg_indexes WHERE indexname = 'ix_webhook_evento_recebido'")).as("o da V1 segue").isEqualTo(1);
		assertThat(numero(banco, "SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_mensagem_wa_msg_id' AND indexdef ILIKE 'CREATE UNIQUE%' "
				+ "AND indexdef ILIKE '%WHERE%wa_msg_id IS NOT NULL%papel%'")).as("único e parcial").isEqualTo(1);
		// o RLS segue forçado nas tabelas (a V9 não cria tabela nem política)
		assertThat(
				numero(banco, "SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity) FROM pg_class WHERE relnamespace = 'public'::regnamespace "
						+ "AND relkind = 'r' AND relname IN ('webhook_evento', 'mensagem')"))
				.isEqualTo(2);
	}

	@Test
	void caf3_34_duplicata_de_user_falha_com_a_contagem_sem_apagar_nada_e_sem_vazar_conteudo() {
		var banco = naV7ComDados();
		banco.semearComoDono(1, mensagem(101, "user", SENTINELA_ID), mensagem(101, "user", SENTINELA_ID));
		long mensagens = numero(banco, "SELECT count(*) FROM mensagem");

		assertThatThrownBy(() -> aplicarV9(banco)).hasStackTraceContaining("V9: 1 grupo(s)").hasStackTraceContaining("nada foi apagado")
				.satisfies(erro -> {
					for (Throwable t = erro; t != null; t = t.getCause()) {
						assertThat(String.valueOf(t.getMessage())).as("sem o id da mensagem nem o texto").doesNotContain(SENTINELA_ID)
								.doesNotContain(SENTINELA_TEXTO);
					}
				});

		assertThat(numero(banco, "SELECT count(*) FROM mensagem")).as("nada apagado").isEqualTo(mensagens);
		assertThat(numero(banco, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'webhook_evento' AND column_name = 'estado'"))
				.as("DDL desfeito: a V9 é transacional").isZero();
		assertThat(numero(banco, "SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_mensagem_wa_msg_id'")).isZero();
		assertThat(numero(banco, "SELECT count(*) FROM flyway_schema_history WHERE success AND version = '9'")).isZero();
	}

	@Test
	void caf3_34_duplicata_de_atendente_tambem_falha() {
		var banco = naV7ComDados();
		banco.semearComoDono(1, mensagem(101, "atendente", "WA-ATD"), mensagem(101, "atendente", "WA-ATD"), mensagem(101, "atendente", "WA-ATD"));
		assertThatThrownBy(() -> aplicarV9(banco)).hasStackTraceContaining("V9: 1 grupo(s)");
		assertThat(numero(banco, "SELECT count(*) FROM mensagem WHERE wa_msg_id = 'WA-ATD'")).as("nada apagado").isEqualTo(3);
	}

	@Test
	void caf3_34_o_que_o_indice_nao_cobre_nao_conta_como_duplicata() {
		var banco = naV7ComDados();
		// outra conversa (a 101 tem a semente; a 102 é do mesmo cliente), outro papel, papel assistant e wa_msg_id nulo ou vazio-diferente
		banco.semearComoDono(1, "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (102, 101, 'j-102', 'individual', now())",
				mensagem(101, "user", "W1"), mensagem(102, "user", "W1"), mensagem(101, "atendente", "W1"), mensagem(101, "assistant", "W1"),
				mensagem(101, "assistant", "W1"), mensagem(101, "user", null), mensagem(101, "user", null), mensagem(101, "user", "w1"));
		assertThat(aplicarV9(banco)).isEqualTo(1);
	}

	@Test
	void caf3_34_duplicata_so_no_cliente_2_e_contada_cliente_a_cliente_e_a_soma_vai_na_mensagem() {
		var banco = naV7ComDados();
		long b = cliente2(banco);
		assertThat(b).isEqualTo(2);
		// uma duplicata em cada cliente, e a de B mora em conversa de B: com o RLS forçado, só a contagem cliente a cliente enxerga as duas
		banco.semearComoDono(1, mensagem(101, "user", "DUP-A"), mensagem(101, "user", "DUP-A"));
		banco.semearComoDono(b, mensagem(201, "user", "DUP-B"), mensagem(201, "user", "DUP-B"), mensagem(201, "atendente", "DUP-B2"),
				mensagem(201, "atendente", "DUP-B2"));
		assertThatThrownBy(() -> aplicarV9(banco)).hasStackTraceContaining("V9: 3 grupo(s)");
	}

	@Test
	void caf3_34_duplicata_so_no_cliente_2_basta_para_falhar() {
		var banco = naV7ComDados();
		long b = cliente2(banco);
		banco.semearComoDono(b, mensagem(201, "user", "DUP-B"), mensagem(201, "user", "DUP-B"));
		assertThatThrownBy(() -> aplicarV9(banco)).hasStackTraceContaining("V9: 1 grupo(s)");
	}

	@Test
	void caf3_34_resolvida_a_duplicata_a_v9_roda_na_proxima_tentativa() {
		var banco = naV7ComDados();
		banco.semearComoDono(1, mensagem(101, "user", "DUP"), mensagem(101, "user", "DUP"));
		assertThatThrownBy(() -> aplicarV9(banco)).hasStackTraceContaining("V9: 1 grupo(s)");
		banco.semearComoDono(1, "DELETE FROM mensagem WHERE id = (SELECT max(id) FROM mensagem WHERE wa_msg_id = 'DUP')");
		assertThat(aplicarV9(banco)).isEqualTo(1);
		assertThat(numero(banco, "SELECT count(*) FROM mensagem WHERE wa_msg_id = 'DUP'")).isEqualTo(1);
	}

	@Test
	void caf3_34_a_conferencia_devolve_o_cliente_da_sessao_do_dono_e_o_indice_barra_a_duplicata_depois() throws SQLException {
		var banco = naV7ComDados();
		assertThat(aplicarV9(banco)).isEqualTo(1);
		banco.semearComoDono(1, mensagem(101, "user", "NOVO"));
		assertThatThrownBy(() -> banco.semearComoDono(1, mensagem(101, "user", "NOVO"))).hasMessageContaining("ux_mensagem_wa_msg_id");
		// o papel assistant e o wa_msg_id nulo seguem livres
		banco.semearComoDono(1, mensagem(101, "assistant", "NOVO"), mensagem(101, "assistant", "NOVO"), mensagem(101, "user", null),
				mensagem(101, "user", null));
		// o CHECK do estado
		assertThatThrownBy(
				() -> banco.semearComoDono(1, "INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado) VALUES (101, 'x', now(), 'xyz')"))
				.hasMessageContaining("estado");
	}
}
