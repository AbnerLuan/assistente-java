package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Spec AGD: a V59 só acrescenta (ninguém ganha poder de comandar com a atualização), as duas tabelas novas nascem com RLS forçada e a imagem anterior sobe sobre ela. */
class MigracaoDaV59Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v59_sobe_sobre_a_v58_sem_dar_poder_a_quem_ja_estava_e_a_imagem_anterior_a_ignora() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "58");
		banco.semearComoDono(1,
				"INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'A', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda_aviso_telefone (id, agenda_id, telefone, criado_em) VALUES (1, 1, '5500000000001', now())");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT to_regclass('public.agenda_recado') IS NULL")).isEqualTo("t");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).isEqualTo(UltimaMigracao.TOTAL - 58);

		assertThat(um(s, "SELECT opera FROM agenda_aviso_telefone WHERE id = 1")).isEqualTo("f");
		assertThat(um(s, "SELECT grupo_sem_prefixo FROM agenda WHERE id = 1")).isEqualTo("f");
		for (String tabela : List.of("agenda_recado", "agenda_recado_item")) {
			assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = '" + tabela + "'::regclass")).as(tabela).isEqualTo("t");
			assertThat(um(s, "SELECT count(*) FROM pg_policy WHERE polrelid = '" + tabela + "'::regclass AND polname = 'isolamento_por_cliente'"))
					.isEqualTo("1");
		}
		assertThat(um(s, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'agenda_comando_desfecho_check'")).contains("ignorado");
	}
}
