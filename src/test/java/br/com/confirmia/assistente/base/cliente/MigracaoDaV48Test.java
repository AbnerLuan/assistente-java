package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG5, DG5.2: a V48 acrescenta o espaçamento por número, o aviso do dia, a hora do aviso "sem confirmação", o motivo do envio pulado e a v2 das regras da agenda (por cima da vigente);
 * o que já havia fica como estava.
 */
class MigracaoDaV48Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v48_acrescenta_so_o_que_a_spec_pede() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "47");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.tables WHERE table_name IN ('agenda_envio_numero', 'agenda_aviso_do_dia')")).isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao")).isEqualTo("1");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V48, a V49 e a V50 são novas sobre a V47").isEqualTo(UltimaMigracao.TOTAL - 47);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s,
				"SELECT count(*) FROM pg_class WHERE relname IN ('agenda_envio_numero', 'agenda_aviso_do_dia') AND relrowsecurity AND relforcerowsecurity"))
				.as("RLS ligada e forçada nas duas").isEqualTo("2");
		assertThat(um(s,
				"SELECT count(*) FROM pg_policies WHERE tablename IN ('agenda_envio_numero', 'agenda_aviso_do_dia') AND policyname = 'isolamento_por_cliente'"))
				.isEqualTo("2");
		assertThat(um(s,
				"SELECT string_agg(pg_get_constraintdef(oid), ' ') FROM pg_constraint WHERE conrelid = 'agenda_aviso_do_dia'::regclass AND contype = 'c'"))
				.contains("sem_confirmacao").contains("teto").contains("resumo_da_manha");
		assertThat(um(s, "SELECT column_default FROM information_schema.columns WHERE table_name = 'agenda' AND column_name = 'aviso_sem_confirmacao_hora'"))
				.contains("08:30");
		assertThat(
				um(s, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'agenda_envio' AND column_name = 'motivo' AND is_nullable = 'YES'"))
				.isEqualTo("1");
	}

	@Test
	void a_v2_das_regras_da_agenda_nasce_por_cima_da_vigente_com_o_motivo_da_spec() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao")).as("v1, v2 (AG5) e v3 (AG6)").isEqualTo("3");
		assertThat(um(s, "SELECT motivo FROM equipe.ia_regras_da_agenda_versao WHERE versao = 2")).isEqualTo("AG5: confirmação");
		assertThat(um(s, "SELECT texto FROM equipe.ia_regras_da_agenda_versao WHERE versao = 2")).contains("confirmação pedida em").contains("agenda_confirmar")
				.endsWith("- Termine sempre com decidir.");
	}

	@Test
	void com_uma_versao_propria_do_dono_a_v2_da_spec_nao_e_publicada_por_cima() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "47");
		try (var c = banco.comoDonoNaCamada().getConnection(); var st = c.createStatement()) {
			st.execute("INSERT INTO equipe.ia_regras_da_agenda_versao (versao, texto, publicado_em, motivo) VALUES (2, '- do dono', now(), 'dono')");
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT texto FROM equipe.ia_regras_da_agenda_versao WHERE versao = 2")).as("o histórico guarda a dele").isEqualTo("- do dono");
		assertThat(um(s, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao"))
				.as("decisão do dono: a V48 só publica a v2 se a última é a carga inicial; a V49 publica a v3")
				.isEqualTo("3");
		assertThat(um(s, "SELECT motivo FROM equipe.ia_regras_da_agenda_versao WHERE versao = 3")).isEqualTo("AG6: lista de espera");
		assertThat(um(s, "SELECT r_versao FROM equipe.ia_regras_da_agenda_publicada()")).isEqualTo("3");
	}
}
