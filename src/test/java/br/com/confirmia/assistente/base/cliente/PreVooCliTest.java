package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * O pré-voo do deploy (spec vistoria X3, DX3.1, CAX3.1): aplica as migrações como o dono e roda a conferência do isolamento como a aplicação,
 * contra o banco, sem subir o app. Sai com 0 (aprovado), 1 (recusado) ou 2 (ambiente incompleto).
 */
class PreVooCliTest {

	private final ByteArrayOutputStream saida = new ByteArrayOutputStream();
	private final ByteArrayOutputStream erro = new ByteArrayOutputStream();

	private Map<String, String> ambiente(Banco banco) {
		var ambiente = new HashMap<String, String>();
		ambiente.put("ASSISTENTE_DB_URL", banco.url());
		ambiente.put("ASSISTENTE_DB_USUARIO", PostgresDeTeste.APP);
		ambiente.put("ASSISTENTE_DB_SENHA", banco.senhaDaApp());
		ambiente.put("ASSISTENTE_DB_DONO_USUARIO", PostgresDeTeste.DONO);
		ambiente.put("ASSISTENTE_DB_DONO_SENHA", banco.senhaDoDono());
		return ambiente;
	}

	private int rodar(Map<String, String> ambiente) {
		return PreVooCli.executar(ambiente, new PrintStream(saida, true, StandardCharsets.UTF_8), new PrintStream(erro, true, StandardCharsets.UTF_8));
	}

	private String texto() {
		return saida.toString(StandardCharsets.UTF_8) + erro.toString(StandardCharsets.UTF_8);
	}

	@Test
	void banco_certo_sai_com_0() {
		Banco banco = PostgresDeTeste.migrado();
		assertThat(rodar(ambiente(banco))).isEqualTo(0);
		assertThat(texto()).contains("pré-voo aprovado");
	}

	@Test
	void banco_vazio_e_migrado_pelo_dono_e_aprovado() throws Exception {
		Banco banco = PostgresDeTeste.vazio();
		assertThat(rodar(ambiente(banco))).isEqualTo(0);
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("select count(*) from flyway_schema_history where success")) {
			rs.next();
			assertThat(rs.getInt(1)).isGreaterThan(5);
		}
	}

	@Test
	void tabela_sem_rls_no_banco_sai_com_1_e_diz_qual() throws Exception {
		Banco banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE zz_backup_config_teste (id bigint, tenant_id bigint)");
		}
		assertThat(rodar(ambiente(banco))).isEqualTo(1);
		assertThat(texto()).contains("sem RLS ligada e forçada").contains("zz_backup_config_teste").doesNotContain("pré-voo aprovado");
	}

	@Test
	void tabela_sem_tenant_id_e_sem_rls_tambem_sai_com_1() throws Exception {
		Banco banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE zz_backup_solta (id bigint)");
		}
		assertThat(rodar(ambiente(banco))).isEqualTo(1);
		assertThat(texto()).contains("zz_backup_solta");
	}

	@Test
	void sem_o_ambiente_do_banco_sai_com_2_sem_tocar_em_nada() {
		var ambiente = new HashMap<String, String>();
		ambiente.put("ASSISTENTE_DB_URL", "jdbc:postgresql://nao-existe.invalid:5432/x");
		assertThat(rodar(ambiente)).isEqualTo(2);
		assertThat(texto()).contains("ASSISTENTE_DB_USUARIO").contains("ASSISTENTE_DB_DONO_SENHA");
	}

	@Test
	void nunca_imprime_as_senhas() throws Exception {
		Banco banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE zz_backup_senha (id bigint, tenant_id bigint)");
		}
		rodar(ambiente(banco));
		assertThat(texto()).doesNotContain(banco.senhaDoDono()).doesNotContain(banco.senhaDaApp());
	}

	@Test
	void banco_inalcancavel_sai_com_1_e_so_a_classe_do_erro() {
		var ambiente = ambiente(PostgresDeTeste.migrado());
		ambiente.put("ASSISTENTE_DB_URL", "jdbc:postgresql://127.0.0.1:1/x?connectTimeout=2");
		assertThat(rodar(ambiente)).isEqualTo(1);
		assertThat(texto()).contains("pré-voo reprovado").doesNotContain(PostgresDeTeste.DONO);
	}
}
