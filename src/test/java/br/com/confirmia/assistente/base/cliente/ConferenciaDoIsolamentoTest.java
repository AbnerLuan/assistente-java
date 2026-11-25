package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/** A subida recusa um banco sem o isolamento (spec F2a, achado da revisão): RLS desligada ou sem FORCE, ou marcas do voltar-f2a.sql. */
class ConferenciaDoIsolamentoTest {

	private Banco banco;
	private HikariDataSource pool;
	private ConferenciaDoIsolamento conferencia;

	@BeforeEach
	void montar() {
		banco = PostgresDeTeste.migrado();
		pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		conferencia = new ConferenciaDoIsolamento(JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC")))));
	}

	@AfterEach
	void fechar() {
		pool.close();
	}

	private void comoDono(String... comandos) throws Exception {
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
	}

	@Test
	void banco_na_v5_com_o_rls_ligado_sobe() {
		assertThatCode(conferencia::conferir).doesNotThrowAnyException();
	}

	@Test
	void tabela_sem_force_recusa_e_cita_a_tabela_e_o_caminho() throws Exception {
		comoDono("ALTER TABLE fato NO FORCE ROW LEVEL SECURITY");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("fato")
				.hasMessageContaining("restaure o backup anterior à V4");
	}

	@Test
	void tabela_com_rls_desligada_recusa() throws Exception {
		comoDono("ALTER TABLE conversa NO FORCE ROW LEVEL SECURITY", "ALTER TABLE conversa DISABLE ROW LEVEL SECURITY");
		assertThatThrownBy(conferencia::conferir).hasMessageContaining("conversa");
	}

	@Test
	void cliente_sem_rls_tambem_recusa() throws Exception {
		comoDono("ALTER TABLE cliente NO FORCE ROW LEVEL SECURITY");
		assertThatThrownBy(conferencia::conferir).hasMessageContaining("cliente");
	}

	@Test
	void banco_que_passou_pelo_voltar_f2a_recusa_pelo_rls_e_pelas_marcas() throws Exception {
		comoDono(Files.readString(Path.of("deploy/vps/voltar-f2a.sql")));
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("sem RLS")
				.hasMessageContaining("restaure o backup");
	}

	@Test
	void so_as_marcas_do_voltar_tambem_recusam() throws Exception {
		comoDono("CREATE UNIQUE INDEX volta_f2a_admin_jid ON admin (jid)");
		assertThatThrownBy(conferencia::conferir).hasMessageContaining("volta_f2a_admin_jid").hasMessageContaining("restaure o backup");
	}
}
