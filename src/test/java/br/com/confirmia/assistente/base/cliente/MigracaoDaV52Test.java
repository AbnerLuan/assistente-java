package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAX11.4 (spec X lote 3, DXL3.2 e DXL3.3): a V52 acrescenta {@code atendimento_config.acompanhado_ate}; os números que já estão em {@code sombra} ganham
 * {@code atualizado_em + 7 dias} em todos os clientes, os outros ficam nulos, e a RLS volta ligada e forçada.
 */
class MigracaoDaV52Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	@Test
	void a_v52_preenche_o_termino_so_dos_numeros_em_sombra_de_todos_os_clientes() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "51");
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(1,
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (1, 'a', 'a', now()), (2, 'b', 'b', now())",
				"INSERT INTO atendimento_config (numero_id, modo, atualizado_em) VALUES (1, 'sombra', '2026-12-01T10:00:00Z'), (2, 'ia_primeiro', '2026-12-01T10:00:00Z')");
		banco.semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (3, 'c', 'c', now())",
				"INSERT INTO atendimento_config (numero_id, modo, atualizado_em) VALUES (3, 'sombra', '2026-12-02T12:00:00Z')");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'atendimento_config' AND column_name = 'acompanhado_ate'"))
				.isEqualTo("0");

		assertThat(SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "52")).as("a V52 é nova sobre a V51").isEqualTo(1);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo("52");
		assertThat(um(s, "SELECT count(*) FROM atendimento_config WHERE numero_id = 1 AND acompanhado_ate = atualizado_em + interval '7 days'"))
				.as("em sombra: atualizado_em + 7 dias")
				.isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM atendimento_config WHERE numero_id = 3 AND acompanhado_ate = atualizado_em + interval '7 days'"))
				.as("o outro cliente também")
				.isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM atendimento_config WHERE numero_id = 2 AND acompanhado_ate IS NULL")).as("fora de sombra fica nulo")
				.isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM atendimento_config WHERE modo = 'sombra' AND acompanhado_ate IS NULL")).isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM pg_class WHERE relname = 'atendimento_config' AND relrowsecurity AND relforcerowsecurity"))
				.as("RLS ligada e forçada de volta")
				.isEqualTo("1");
	}
}
