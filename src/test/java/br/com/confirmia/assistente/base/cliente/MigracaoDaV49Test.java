package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG6, DG6.11: a V49 acrescenta a fila de vagas (RLS forçada e a política), o pendente da oferta e a origem da entrada, o único parcial por conversa e serviço e a versão das regras da agenda
 * (por cima da vigente); o que já havia fica como estava.
 */
class MigracaoDaV49Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v49_acrescenta_so_o_que_a_spec_pede() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "48");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.tables WHERE table_name = 'agenda_vaga'")).isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao")).isEqualTo("2");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V49 e a V50 são novas sobre a V48").isEqualTo(UltimaMigracao.TOTAL - 48);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM pg_class WHERE relname = 'agenda_vaga' AND relrowsecurity AND relforcerowsecurity")).as("RLS ligada e forçada")
				.isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM pg_policies WHERE tablename = 'agenda_vaga' AND policyname = 'isolamento_por_cliente'")).isEqualTo("1");
		assertThat(um(s,
				"SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid = 'agenda_vaga'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%motivo%'"))
				.contains("cancelado").contains("remarcado").contains("expirado").contains("bloqueio_removido");
		assertThat(um(s,
				"SELECT count(*) FROM information_schema.columns WHERE table_name = 'agenda_espera' AND column_name = 'compromisso_id' AND is_nullable = 'YES'"))
				.isEqualTo("1");
		assertThat(um(s, "SELECT column_default FROM information_schema.columns WHERE table_name = 'agenda_espera' AND column_name = 'origem'")).contains("ia");
		assertThat(um(s, "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'ux_agenda_espera_conversa_servico'::regclass"))
				.contains("UNIQUE")
				.contains("conversa_id, servico_id").contains("ativa").contains("ofertada");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'agenda_espera_compromisso_fk'"))
				.contains("ON DELETE SET NULL (compromisso_id)");
	}

	@Test
	void a_versao_das_regras_da_agenda_nasce_por_cima_da_vigente_com_as_regras_da_lista_de_espera() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT motivo FROM equipe.ia_regras_da_agenda_versao WHERE versao = 3")).isEqualTo("AG6: lista de espera");
		assertThat(um(s, "SELECT r_versao FROM equipe.ia_regras_da_agenda_publicada()")).isEqualTo("3");
		assertThat(um(s, "SELECT r_texto FROM equipe.ia_regras_da_agenda_publicada()")).contains("oferta da lista de espera").contains("agenda_lista_de_espera")
				.contains("confirmação pedida em").contains("Nunca prometa que vai abrir").endsWith("- Termine sempre com decidir.");
		assertThat(um(s, "SELECT texto FROM equipe.ia_regras_da_agenda_versao WHERE versao = 2")).as("a anterior fica no histórico, como estava")
				.doesNotContain("lista de espera");
	}

	@Test
	void sem_a_linha_final_a_versao_do_dono_ganha_as_regras_no_fim() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "48");
		try (var c = banco.comoDonoNaCamada().getConnection(); var st = c.createStatement()) {
			st.execute("INSERT INTO equipe.ia_regras_da_agenda_versao (versao, texto, publicado_em, motivo) VALUES (3, '- do dono', now(), 'dono')");
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT texto FROM equipe.ia_regras_da_agenda_versao WHERE versao = 3")).isEqualTo("- do dono");
		assertThat(um(s, "SELECT texto FROM equipe.ia_regras_da_agenda_versao WHERE versao = 4"))
				.startsWith("- do dono\n- Se um compromisso mostra \"oferta da lista de espera\"");
	}
}
