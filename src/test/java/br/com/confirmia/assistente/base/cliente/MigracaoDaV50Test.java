package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG7, DG7.3, DG7.8, DG7.9 e DG7.10: a V50 acrescenta o registro dos comandos do grupo e os telefones do dono (RLS forçada e a política), os avisos e a hora do resumo na agenda (com os
 * padrões), o destino na chave do aviso do dia e o tipo {@code agenda_comando} em {@code uso}; o que já havia fica como estava.
 */
class MigracaoDaV50Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v50_acrescenta_so_o_que_a_spec_pede() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "49");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.tables WHERE table_name IN ('agenda_comando', 'agenda_aviso_telefone')")).isEqualTo("0");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V50 é nova sobre a V49").isEqualTo(UltimaMigracao.TOTAL - 49);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(
				um(s, "SELECT count(*) FROM pg_class WHERE relname IN ('agenda_comando', 'agenda_aviso_telefone') AND relrowsecurity AND relforcerowsecurity"))
				.as("RLS ligada e forçada").isEqualTo("2");
		assertThat(um(s,
				"SELECT count(*) FROM pg_policies WHERE tablename IN ('agenda_comando', 'agenda_aviso_telefone') AND policyname = 'isolamento_por_cliente'"))
				.isEqualTo("2");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'agenda_comando_unico'"))
				.contains("tenant_id, numero_id, wa_msg_id");
		assertThat(um(s,
				"SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid = 'agenda_comando'::regclass AND pg_get_constraintdef(oid) LIKE '%desfecho%'"))
				.contains("executado").contains("pergunta").contains("recusado").contains("limite").contains("erro").contains("fora_do_contrato");
		assertThat(um(s,
				"SELECT count(*) FROM information_schema.columns WHERE table_name = 'agenda_comando' AND column_name IN ('texto', 'participante', 'remetente', 'jid')"))
				.as("nunca o texto nem o participante").isEqualTo("0");
		assertThat(um(s, "SELECT column_default FROM information_schema.columns WHERE table_name = 'agenda' AND column_name = 'resumo_hora'"))
				.contains("07:30");
		assertThat(um(s, "SELECT column_default FROM information_schema.columns WHERE table_name = 'agenda' AND column_name = 'avisos_json'"))
				.contains("marcado_ia")
				.contains("remarcado_ia").contains("cancelado_ia").contains("pendente").contains("espera").contains("resumo").contains("sem_confirmacao");
		assertThat(um(s, "SELECT column_default FROM information_schema.columns WHERE table_name = 'agenda_aviso_do_dia' AND column_name = 'destino'"))
				.contains("grupo");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid = 'agenda_aviso_do_dia'::regclass AND contype = 'p'"))
				.contains("destino");
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'uso_tipo_check'")).contains("agenda_comando")
				.contains("agenda_sugestao");
	}
}
