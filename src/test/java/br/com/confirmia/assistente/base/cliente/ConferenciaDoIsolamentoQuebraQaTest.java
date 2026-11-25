package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.Statement;
import java.time.ZoneId;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * QA da F2a: o que a {@code ConferenciaDoIsolamento} (a barreira de subida) deixa passar. Cada teste monta um banco que NÃO isola de verdade e
 * espera que a subida seja recusada.
 */
class ConferenciaDoIsolamentoQuebraQaTest {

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

	private void comoSuper(String... comandos) throws Exception {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
	}

	@Test
	void qa_tabela_de_negocio_nova_com_tenant_id_sem_rls_e_recusada() throws Exception {
		comoDono("CREATE TABLE nova (id bigint PRIMARY KEY, tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id))");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("nova");
	}

	@Test
	void qa_tabela_de_negocio_nova_sem_tenant_id_e_sem_rls_e_recusada() throws Exception {
		// o dono esqueceu a coluna e a política: dado de todos os clientes numa tabela que a aplicação lê e escreve (ADC concede ao usuário da app)
		comoDono("CREATE TABLE nova_sem_nada (id bigint PRIMARY KEY, segredo text)");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("nova_sem_nada");
	}

	@Test
	void qa_tabela_com_rls_forcada_e_sem_nenhuma_politica_e_recusada() throws Exception {
		// falha fechado (ninguém lê nem escreve), mas a aplicação sobe "saudável" com uma tabela inutilizável: é melhor recusar a subida
		comoDono("CREATE TABLE nova (id bigint PRIMARY KEY, tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id))",
				"ALTER TABLE nova ENABLE ROW LEVEL SECURITY", "ALTER TABLE nova FORCE ROW LEVEL SECURITY");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("nova");
	}

	@Test
	void qa_politica_permissiva_using_true_em_tabela_de_negocio_e_recusada() throws Exception {
		comoDono("DROP POLICY isolamento_por_cliente ON conversa", "CREATE POLICY isolamento_por_cliente ON conversa USING (true) WITH CHECK (true)");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("conversa");
	}

	@Test
	void qa_segunda_politica_permissiva_somada_a_original_e_recusada() throws Exception {
		// políticas permissivas se somam com OR: uma segunda "USING (true)" desfaz o isolamento sem mexer na original
		comoDono("CREATE POLICY extra ON mensagem USING (true)");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("mensagem");
	}

	@Test
	void qa_politica_so_para_select_sem_with_check_e_recusada() throws Exception {
		comoDono("DROP POLICY isolamento_por_cliente ON fato",
				"CREATE POLICY isolamento_por_cliente ON fato FOR SELECT USING (tenant_id = app_cliente_atual())");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("fato");
	}

	@Test
	void qa_politica_que_compara_com_outra_coisa_que_o_cliente_da_conexao_e_recusada() throws Exception {
		comoDono("DROP POLICY isolamento_por_cliente ON lembrete",
				"CREATE POLICY isolamento_por_cliente ON lembrete USING (tenant_id = app_cliente_atual() OR tenant_id = 1) WITH CHECK (tenant_id = app_cliente_atual())");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("lembrete");
	}

	@Test
	void qa_funcao_do_cliente_atual_trocada_por_uma_constante_e_recusada() throws Exception {
		comoDono("CREATE OR REPLACE FUNCTION app_cliente_atual() RETURNS bigint LANGUAGE sql STABLE AS $$ SELECT 1::bigint $$");
		assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("app_cliente_atual");
	}

	@Test
	void qa_usuario_da_aplicacao_com_bypassrls_e_recusado() throws Exception {
		comoSuper("CREATE ROLE qa_bypass LOGIN NOSUPERUSER BYPASSRLS PASSWORD 'senha-sintetica-qa'", "GRANT USAGE ON SCHEMA public TO qa_bypass",
				"GRANT SELECT ON ALL TABLES IN SCHEMA public TO qa_bypass");
		try {
			var fonte = new PGSimpleDataSource();
			fonte.setUrl(banco.url());
			fonte.setUser("qa_bypass");
			fonte.setPassword("senha-sintetica-qa");
			var comBypass = new ConferenciaDoIsolamento(JdbcClient.create(ClienteNaConexao.envolver(fonte)));
			assertThatThrownBy(comBypass::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("BYPASSRLS");
		}
		finally {
			comoSuper("DROP OWNED BY qa_bypass", "DROP ROLE qa_bypass");
		}
	}

	@Test
	void qa_aplicacao_conectada_como_superusuario_e_recusada() {
		DataSource comoSuperusuario = ClienteNaConexao.envolver(banco.comoSuperusuario());
		var conferenciaSuper = new ConferenciaDoIsolamento(JdbcClient.create(comoSuperusuario));
		assertThatThrownBy(conferenciaSuper::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining("superusuário");
	}
}
