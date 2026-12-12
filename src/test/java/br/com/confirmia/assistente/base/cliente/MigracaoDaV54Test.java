package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec X lote 6 (DX20.2, CAX20.10): a V54 acrescenta {@code equipe.ativacao.conta_de_teste} (padrão falso, nenhuma conta marcada pela migração) e o histórico da marca na camada da equipe com RLS
 * ligada e forçada; as funções da cobrança e da contagem de aprovados trazem e respeitam a marca; o que já havia fica como estava.
 */
class MigracaoDaV54Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v54_acrescenta_a_coluna_e_o_historico_com_rls_forcada_e_nao_marca_ninguem() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, UltimaMigracao.anteriorA(54));
		var s = banco.comoSuperusuario();
		assertThat(um(s,
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'ativacao' AND column_name = 'conta_de_teste'"))
				.isEqualTo("0");
		// uma ativação anterior à V54 (sem a coluna): depois dela, não é conta de teste
		um(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (7, 'Clinica Sintetica', 'ativo') RETURNING 1");
		um(s, "INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em) VALUES (7, 1, 'estetica', 'autocadastro', now(), now()) RETURNING 1");

		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT conta_de_teste::text FROM equipe.ativacao WHERE cliente_id = 7")).as("a migração não marca ninguém").isEqualTo("false");
		assertThat(um(s,
				"SELECT column_default FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'ativacao' AND column_name = 'conta_de_teste'"))
				.isEqualTo("false");
		assertThat(um(s,
				"SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'equipe' AND c.relname = 'historico_da_conta_de_teste' "
						+ "AND c.relrowsecurity AND c.relforcerowsecurity"))
				.as("RLS ligada e forçada").isEqualTo("1");
		assertThat(um(s,
				"SELECT count(*) FROM pg_policies WHERE schemaname = 'equipe' AND tablename = 'historico_da_conta_de_teste' AND policyname = 'camada_da_equipe'"))
				.isEqualTo("1");
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'equipe.historico_da_conta_de_teste', 'UPDATE')::text"))
				.as("só lê e insere").isEqualTo("false");
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'equipe.historico_da_conta_de_teste', 'INSERT')::text")).isEqualTo("true");
	}

	@Test
	void as_funcoes_substituidas_trazem_a_marca_e_a_conta_marcada_sai_da_contagem_de_aprovados() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		um(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (8, 'Clinica Sintetica 8', 'ativo') RETURNING 1");
		um(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (9, 'Clinica Sintetica 9', 'ativo') RETURNING 1");
		um(s, "INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em, conta_de_teste) VALUES "
				+ "(8, 1, 'estetica', 'autocadastro', now(), now(), true), (9, 1, 'estetica', 'autocadastro', now(), now(), false) RETURNING 1");
		assertThat(um(s, "SELECT equipe.aprovados_desde(now() - interval '1 day')::text")).as("só a conta comum").isEqualTo("1");
		assertThat(um(s, "SELECT pg_get_functiondef('equipe.fatos_da_cobranca(bigint)'::regprocedure) LIKE '%conta_de_teste%'")).isEqualTo("t");
		assertThat(um(s, "SELECT pg_get_userbyid(proowner) FROM pg_proc WHERE oid = 'equipe.fatos_da_cobranca(bigint)'::regprocedure")).as("o dono não muda")
				.isEqualTo(SchemaDoPostgres.PAPEL_RESOLVEDOR);
	}
}
