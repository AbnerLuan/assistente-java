package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG4, DG4.8 e DG4.9: a V47 acrescenta {@code agenda_envio.evento_id}, o estado e os tipos novos (com o único por evento e o antigo só para o envio sem evento), a coluna
 * {@code atendimento_pedido.agenda_json} e a camada das regras da agenda com a versão 1 de semente; o que já havia fica como estava.
 */
class MigracaoDaV47Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v47_acrescenta_so_o_que_a_spec_pede_e_nao_muda_o_que_havia() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "46");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'agenda_envio' AND column_name IN ('evento_id', 'estado')"))
				.isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'atendimento_pedido' AND column_name = 'agenda_json'"))
				.isEqualTo("0");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V47 e a V48 são novas sobre a V46").isEqualTo(UltimaMigracao.TOTAL - 46);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s,
				"SELECT count(*) FROM information_schema.columns WHERE table_name = 'agenda_envio' AND column_name = 'evento_id' AND is_nullable = 'YES'"))
				.isEqualTo("1");
		assertThat(um(s, "SELECT column_default FROM information_schema.columns WHERE table_name = 'agenda_envio' AND column_name = 'estado'"))
				.contains("enviada");
		assertThat(um(s,
				"SELECT count(*) FROM information_schema.columns WHERE table_name = 'atendimento_pedido' AND column_name = 'agenda_json' AND is_nullable = 'YES'"))
				.isEqualTo("1");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'agenda_envio_tipo_check'")).contains("resposta_da_agenda")
				.contains("expirado").contains("confirmacao");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'agenda_envio_estado_check'")).contains("reservada")
				.contains("incerta")
				.contains("pulada");
		assertThat(um(s, "SELECT indexdef FROM pg_indexes WHERE indexname = 'ux_agenda_envio_evento'")).contains("tenant_id, evento_id, tipo")
				.contains("evento_id IS NOT NULL");
		assertThat(um(s, "SELECT indexdef FROM pg_indexes WHERE indexname = 'ux_agenda_envio_compromisso'")).contains("evento_id IS NULL");
		assertThat(um(s, "SELECT count(*) FROM pg_constraint WHERE conname = 'agenda_envio_evento_fk' AND confdeltype = 'c'")).as("FK composta com CASCADE")
				.isEqualTo("1");
	}

	@Test
	void as_regras_da_agenda_v1_nascem_da_migracao_e_a_funcao_le_a_ultima() {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "47");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao")).isEqualTo("1");
		assertThat(um(s, "SELECT versao FROM equipe.ia_regras_da_agenda_versao")).isEqualTo("1");
		assertThat(um(s, "SELECT r_versao FROM equipe.ia_regras_da_agenda_publicada()")).isEqualTo("1");
		assertThat(um(s, "SELECT r_texto FROM equipe.ia_regras_da_agenda_publicada()")).startsWith("- Só ofereça horários devolvidos por agenda_horarios")
				.endsWith("- Termine sempre com decidir.");
		assertThat(um(s, "SELECT count(*) FROM pg_class WHERE relname = 'ia_regras_da_agenda_versao' AND relforcerowsecurity")).as("RLS forçada")
				.isEqualTo("1");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'ia_rascunho_camada_check'")).contains("regras_da_agenda");
	}
}
