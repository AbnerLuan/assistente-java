package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.Comparator;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * CA02.15 (D4): toda conexão do Java liga as pragmas do Python (db.py:72-74): foreign_keys=ON, busy_timeout=5000 e
 * journal_mode=WAL (esta só em banco de arquivo). O application.properties de teste NÃO traz as pragmas na URL: elas
 * precisam nascer da configuração de produção (o sqlite-jdbc, um DataSource ou o init da conexão).
 */
class PragmasDoSqliteTest extends TesteBase {

	@Autowired
	private DataSource dataSource;

	private static String pragma(Connection c, String nome) throws Exception {
		try (var st = c.createStatement(); var rs = st.executeQuery("PRAGMA " + nome)) {
			rs.next();
			return rs.getString(1);
		}
	}

	@Test
	void ca02_15_a_conexao_do_banco_de_teste_tem_foreign_keys_1_e_busy_timeout_5000() throws Exception {
		for (int i = 0; i < 3; i++) {
			try (var c = dataSource.getConnection()) {
				assertThat(pragma(c, "foreign_keys")).as("foreign_keys, conexão " + i).isEqualTo("1");
				assertThat(pragma(c, "busy_timeout")).as("busy_timeout, conexão " + i).isEqualTo("5000");
			}
		}
	}

	@Test
	void ca02_15_o_jdbc_client_da_aplicacao_ve_as_mesmas_pragmas() {
		assertThat(jdbc.sql("PRAGMA foreign_keys").query(Integer.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("PRAGMA busy_timeout").query(Integer.class).single()).isEqualTo(5000);
	}

	@Test
	void ca02_15_com_foreign_keys_ligado_a_fk_de_conversa_recusa_o_numero_inexistente_e_o_delete_com_conversa() {
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES "
				+ "(987654, 'x@s.whatsapp.net', 'individual', '2026-10-01T00:00:00')").update())
				.hasMessageContaining("FOREIGN KEY");
		jdbc.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (5, 'fk', 'FK', '2026-10-01T00:00:00')")
				.update();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES "
				+ "(5, 'x@s.whatsapp.net', 'individual', '2026-10-01T00:00:00')").update();
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM numero WHERE id = 5").update()).hasMessageContaining("FOREIGN KEY");
	}

	@Test
	void ca02_15_com_foreign_keys_ligado_a_exclusao_do_numero_leva_as_filhas_em_cascata() {
		jdbc.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (6, 'cascata', 'C', '2026-10-01T00:00:00')")
				.update();
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (6, 'X', '2026-10-01T00:00:00')")
				.update();
		jdbc.sql("DELETE FROM numero WHERE id = 6").update();
		assertThat(jdbc.sql("SELECT count(*) FROM webhook_evento WHERE numero_id = 6").query(Integer.class).single())
				.isZero();
	}

	@Test
	void ca02_15_em_banco_de_arquivo_a_conexao_tem_wal_foreign_keys_e_busy_timeout() throws Exception {
		Path pasta = Files.createTempDirectory("pragmas-spec02");
		try {
			String url = "jdbc:sqlite:" + pasta.resolve("pragmas.db").toString().replace('\\', '/');
			try (var ctx = SubidaDaAplicacaoTest.subir(Map.of("spring.datasource.url", url))) {
				var ds = ctx.getBean(DataSource.class);
				for (int i = 0; i < 3; i++) {
					try (var c = ds.getConnection()) {
						assertThat(pragma(c, "journal_mode")).as("journal_mode, conexão " + i).isEqualToIgnoringCase("wal");
						assertThat(pragma(c, "foreign_keys")).as("foreign_keys, conexão " + i).isEqualTo("1");
						assertThat(pragma(c, "busy_timeout")).as("busy_timeout, conexão " + i).isEqualTo("5000");
					}
				}
				var client = ctx.getBean(JdbcClient.class);
				assertThat(client.sql("PRAGMA journal_mode").query(String.class).single()).isEqualToIgnoringCase("wal");
				client.sql("CREATE TABLE sonda (x INTEGER)").update(); // grava o cabeçalho do arquivo em modo WAL
			}
			// o modo WAL fica gravado no arquivo: uma conexão crua de fora também o vê
			try (var c = java.sql.DriverManager.getConnection(url)) {
				assertThat(pragma(c, "journal_mode")).isEqualToIgnoringCase("wal");
			}
		}
		finally {
			try (var arquivos = Files.walk(pasta)) {
				arquivos.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
			}
		}
	}
}
