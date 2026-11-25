package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.Statement;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F2a: o que o {@code CatalogoDoIsolamentoTest} (as regras do catálogo, em tempo de teste) deixa passar num banco de rascunho. Cada teste
 * quebra o isolamento por um caminho que a regra deveria apontar.
 */
class CatalogoDoIsolamentoQuebraQaTest {

	private static void comoDono(javax.sql.DataSource dono, String... comandos) throws Exception {
		try (Connection c = dono.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
	}

	@Test
	void qa_a_regra_do_catalogo_pega_politica_isolamento_por_cliente_trocada_por_using_true() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "DROP POLICY isolamento_por_cliente ON conversa",
				"CREATE POLICY isolamento_por_cliente ON conversa USING (true) WITH CHECK (true)");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeIsolamento(banco.comoDonoSemCliente())).anyMatch(v -> v.startsWith("conversa: USING da política"));
	}

	@Test
	@Disabled("achado QA (medio): a regra só lê a política de nome isolamento_por_cliente; uma SEGUNDA política permissiva (USING (true)), de outro nome, "
			+ "soma por OR e anula o isolamento sem que violacoesDeIsolamento acuse. Nasce em CatalogoDoIsolamentoTest.violacoesDaTabela: falta exigir que "
			+ "pg_policy tenha exatamente uma política por tabela")
	void qa_segunda_politica_permissiva_de_outro_nome_reprova() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "CREATE POLICY liberar_geral ON mensagem USING (true)");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeIsolamento(banco.comoDonoSemCliente())).isNotEmpty();
	}

	@Test
	@Disabled("achado QA (baixo): a regra não confere app_cliente_atual(); redefinida como constante a regra segue verde. Falta comparar pg_get_functiondef "
			+ "com o texto da V4 em CatalogoDoIsolamentoTest")
	void qa_funcao_app_cliente_atual_redefinida_reprova() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "CREATE OR REPLACE FUNCTION app_cliente_atual() RETURNS bigint LANGUAGE sql STABLE AS $$ SELECT 1::bigint $$");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeIsolamento(banco.comoDonoSemCliente())).isNotEmpty();
	}

	@Test
	void qa_a_regra_pega_politica_restritiva_ou_so_de_select_ou_para_um_papel() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "DROP POLICY isolamento_por_cliente ON fato",
				"CREATE POLICY isolamento_por_cliente ON fato FOR SELECT USING (tenant_id = app_cliente_atual())");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeIsolamento(banco.comoDonoSemCliente())).anyMatch(v -> v.startsWith("fato:"));
	}

	@Test
	void qa_a_regra_pega_tenant_id_que_aceita_nulo_default_fixo_e_ausencia_de_fk() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "ALTER TABLE uso ALTER COLUMN tenant_id DROP NOT NULL", "ALTER TABLE uso ALTER COLUMN tenant_id SET DEFAULT 1");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeIsolamento(banco.comoDonoSemCliente())).contains("uso: tenant_id aceita nulo",
				"uso: tenant_id sem DEFAULT app_cliente_atual()");
	}

	@Test
	void qa_a_regra_de_chaves_pega_unica_global_nova_em_coluna_de_negocio_inclusive_parcial_e_por_expressao() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "CREATE UNIQUE INDEX qa_parcial ON lembrete (texto) WHERE texto <> ''");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeChaves(banco.comoDonoSemCliente())).anyMatch(v -> v.contains("qa_parcial"));
	}

	@Test
	@Disabled("achado QA (baixo): índice único por expressão (lower(texto)) tem indkey = 0 e array_agg devolve NULL: violacoesDeChaves lança NullPointerException "
			+ "em vez de listar a violação (CatalogoDoIsolamentoTest.java:178, rs.getArray(3).getArray()). O build reprova, mas sem dizer qual índice")
	void qa_a_regra_de_chaves_pega_unica_por_expressao_sem_tenant_id() throws Exception {
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "CREATE UNIQUE INDEX qa_expressao ON lembrete (lower(texto))");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeChaves(banco.comoDonoSemCliente())).as("índice único por expressão (indkey = 0) sem tenant_id")
				.anyMatch(v -> v.contains("qa_expressao"));
	}

	@Test
	void qa_a_regra_de_chaves_pega_fk_composta_que_aponta_so_para_o_id_do_pai_com_tenant_id_na_filha() throws Exception {
		// FK (tenant_id, conversa_id) -> conversa(tenant_id, id) é a certa; esta aponta (conversa_id) -> conversa(id) mas com tenant_id apenas na filha
		var banco = PostgresDeTeste.migrado();
		comoDono(banco.comoDonoSemCliente(), "ALTER TABLE perfil ADD CONSTRAINT qa_fk_torta FOREIGN KEY (conversa_id) REFERENCES conversa(id)");
		assertThat(CatalogoDoIsolamentoTest.violacoesDeChaves(banco.comoDonoSemCliente())).anyMatch(v -> v.startsWith("qa_fk_torta"));
	}
}
