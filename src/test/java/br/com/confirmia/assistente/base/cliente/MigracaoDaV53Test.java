package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAX16.7 (spec X lote 4, DXL4.14): a V53 acrescenta {@code anual_parcelas} e {@code anual_parcela_centavos} a {@code equipe.plano} (nulas nos planos que já existem); as duas andam
 * juntas e têm limites (2 a 24 parcelas, parcela positiva). Não é tabela nova: a camada da equipe não tem {@code tenant_id}, então não há política a ligar.
 */
class MigracaoDaV53Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
	}

	/** A 52 é do lote 3: com ela na árvore a V53 é a segunda a aplicar sobre a 51 (ou a primeira sobre a 52); sem ela, a V53 vem logo depois da 51. */
	private static String anteriorA53() {
		return MigracaoDaV53Test.class.getResource("/db/migration/V52__acompanhado_ate.sql") != null ? "52" : "51";
	}

	@Test
	void a_v53_acrescenta_so_duas_colunas_nulas_ao_plano_com_limites() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, anteriorA53());
		var s = banco.comoSuperusuario();
		assertThat(
				um(s, "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'plano' AND column_name LIKE 'anual_%'"))
				.isEqualTo("0");

		assertThat(SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "53")).as("só a V53 é nova sobre a versão anterior").isEqualTo(1);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo("53");
		assertThat(
				um(s, "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'plano' AND column_name LIKE 'anual_%' "
						+ "AND is_nullable = 'YES'"))
				.as("as duas colunas, anuláveis").isEqualTo("2");
		assertThat(um(s, "SELECT count(*) FROM equipe.plano WHERE anual_parcelas IS NOT NULL OR anual_parcela_centavos IS NOT NULL"))
				.as("os planos que já existem ficam sem")
				.isEqualTo("0");
	}

	@Test
	void as_duas_colunas_andam_juntas_e_tem_limite() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		assertThat(tenta(s, "INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('teste-v53', 'Teste', true)")).isTrue();
		assertThat(tenta(s, "UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 23700 WHERE codigo = 'teste-v53'")).as("as duas juntas")
				.isTrue();
		assertThat(tenta(s, "UPDATE equipe.plano SET anual_parcelas = NULL WHERE codigo = 'teste-v53'")).as("só uma nula").isFalse();
		assertThat(tenta(s, "UPDATE equipe.plano SET anual_parcelas = 1, anual_parcela_centavos = 100 WHERE codigo = 'teste-v53'"))
				.as("1 parcela não é parcelamento").isFalse();
		assertThat(tenta(s, "UPDATE equipe.plano SET anual_parcelas = 25, anual_parcela_centavos = 100 WHERE codigo = 'teste-v53'")).as("mais de 24").isFalse();
		assertThat(tenta(s, "UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 0 WHERE codigo = 'teste-v53'")).as("parcela zero").isFalse();
		assertThat(tenta(s, "UPDATE equipe.plano SET anual_parcelas = NULL, anual_parcela_centavos = NULL WHERE codigo = 'teste-v53'"))
				.as("as duas nulas apagam").isTrue();
	}

	private static boolean tenta(javax.sql.DataSource s, String sql) {
		try (var c = s.getConnection(); var st = c.createStatement()) {
			st.executeUpdate(sql);
			return true;
		}
		catch (java.sql.SQLException e) {
			return false;
		}
	}
}
