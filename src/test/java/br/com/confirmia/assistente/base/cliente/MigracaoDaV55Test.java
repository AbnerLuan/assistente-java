package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AS (CAAS.15): a V55 acrescenta à assinatura o checkout e o parcelamento do Asaas (colunas anuláveis e únicas) e alarga o CHECK da periodicidade para {@code anual_parcelado}; a assinatura que
 * já existia fica como estava e a função dos fatos da cobrança passa a trazer o parcelamento (e o do plano). Só aditiva: a imagem anterior segue funcionando ({@link VoltaDaV55ParaV54Test}).
 */
class MigracaoDaV55Test {

	private static String um(javax.sql.DataSource s, String sql) {
		return MigracaoDaV44Test.um(s, sql);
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

	@Test
	void a_v55_acrescenta_as_colunas_anuladas_alarga_o_check_e_nao_mexe_no_que_existia() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, UltimaMigracao.anteriorA(55));
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'assinatura' AND column_name IN "
				+ "('asaas_checkout_id', 'checkout_link', 'checkout_expira_em', 'asaas_parcelamento_id', 'asaas_checkouts_anteriores', 'asaas_duplicada_id')"))
				.isEqualTo("0");
		um(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (7, 'Clinica Sintetica', 'ativo') RETURNING 1");
		um(s, "INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('plano-v55', 'Plano', true) RETURNING 1");
		um(s, "INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) "
				+ "SELECT 7, id, 'mensal', 'teste', now(), now() FROM equipe.plano WHERE codigo = 'plano-v55' RETURNING 1");
		assertThat(tenta(s, "UPDATE equipe.assinatura SET periodicidade = 'anual_parcelado' WHERE cliente_id = 7")).as("antes da V55 o CHECK recusa").isFalse();

		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'assinatura' AND column_name IN "
				+ "('asaas_checkout_id', 'checkout_link', 'checkout_expira_em', 'asaas_parcelamento_id', 'asaas_checkouts_anteriores', 'asaas_duplicada_id') AND is_nullable = 'YES'"))
				.as("as seis, anuláveis").isEqualTo("6");
		assertThat(um(s,
				"SELECT count(*) FROM equipe.assinatura WHERE asaas_checkout_id IS NOT NULL OR asaas_parcelamento_id IS NOT NULL OR checkout_link IS NOT NULL OR asaas_checkouts_anteriores IS NOT NULL OR asaas_duplicada_id IS NOT NULL"))
				.as("a que existia fica sem").isEqualTo("0");
		assertThat(um(s, "SELECT periodicidade FROM equipe.assinatura WHERE cliente_id = 7")).isEqualTo("mensal");
		assertThat(tenta(s, "UPDATE equipe.assinatura SET periodicidade = 'anual_parcelado' WHERE cliente_id = 7")).isTrue();
		assertThat(tenta(s, "UPDATE equipe.assinatura SET periodicidade = 'anual' WHERE cliente_id = 7")).isTrue();
		assertThat(tenta(s, "UPDATE equipe.assinatura SET periodicidade = 'semanal' WHERE cliente_id = 7")).as("o resto continua recusado").isFalse();
		assertThat(tenta(s, "UPDATE equipe.assinatura SET asaas_parcelamento_id = 'ins_a', asaas_checkout_id = 'chk_a' WHERE cliente_id = 7")).isTrue();
		um(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (8, 'Outra Sintetica', 'ativo') RETURNING 1");
		um(s, "INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) "
				+ "SELECT 8, id, 'mensal', 'teste', now(), now() FROM equipe.plano WHERE codigo = 'plano-v55' RETURNING 1");
		assertThat(tenta(s, "UPDATE equipe.assinatura SET asaas_parcelamento_id = 'ins_a' WHERE cliente_id = 8")).as("o parcelamento é único").isFalse();
		assertThat(tenta(s, "UPDATE equipe.assinatura SET asaas_checkout_id = 'chk_a' WHERE cliente_id = 8")).as("o checkout é único").isFalse();
		assertThat(
				tenta(s, "UPDATE equipe.assinatura SET asaas_checkouts_anteriores = ARRAY['chk_velho'], asaas_duplicada_id = 'sub_dup' WHERE cliente_id = 7"))
				.as("anteriores e duplicada").isTrue();
		assertThat(um(s, "SELECT pg_get_functiondef('equipe.fatos_da_cobranca(bigint)'::regprocedure) LIKE '%asaas_parcelamento_id%' "
				+ "AND pg_get_functiondef('equipe.fatos_da_cobranca(bigint)'::regprocedure) LIKE '%anual_parcelas%'")).as("a função traz o parcelamento")
				.isIn("t", "true");
	}
}
