package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Spec X lote 2, DXL2.2 e CAXL2.4: a V51 acrescenta {@code ativacao_etapa} com RLS ligada e forçada e a política {@code isolamento_por_cliente}; o que já havia fica como estava. */
class MigracaoDaV51Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v51_acrescenta_so_a_tabela_das_etapas_com_rls_forcada() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "50");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.tables WHERE table_name = 'ativacao_etapa'")).isEqualTo("0");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V51 e as seguintes são novas sobre a V50").isEqualTo(UltimaMigracao.TOTAL - 50);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM pg_class WHERE relname = 'ativacao_etapa' AND relrowsecurity AND relforcerowsecurity"))
				.as("RLS ligada e forçada")
				.isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM pg_policies WHERE tablename = 'ativacao_etapa' AND policyname = 'isolamento_por_cliente'")).isEqualTo("1");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid = 'ativacao_etapa'::regclass AND contype = 'p'"))
				.contains("tenant_id").contains("etapa");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'ativacao_etapa_etapa_check'")).contains("servicos_conferidos")
				.contains("conversa_de_ativacao");
	}
}
