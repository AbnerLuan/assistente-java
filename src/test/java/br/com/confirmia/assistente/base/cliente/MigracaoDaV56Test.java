package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AS2 (CAAS2.1, CAAS2.2 e CAAS2.4): a V56 cria a linha de {@code equipe.conta} dos clientes que têm dados vigentes e não têm conta, sem tocar em quem já tem, e a gravação dos
 * dados cria a conta ausente. Tudo sintético.
 */
class MigracaoDaV56Test {

	private static String um(DataSource fonte, String consulta) {
		return MigracaoDaV44Test.um(fonte, consulta);
	}

	private static void executar(DataSource fonte, String comando) {
		try (var c = fonte.getConnection(); var s = c.createStatement()) {
			s.execute(comando);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void o_backfill_cria_a_conta_de_quem_tem_dados_e_nao_tem_conta_e_nao_toca_em_quem_ja_tem() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, UltimaMigracao.anteriorA(56));
		var s = banco.comoSuperusuario();
		executar(s,
				"INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Com conta', 'ativo'), (3, 'Sem conta', 'ativo'), (4, 'Sem dados', 'ativo'), (5, 'Sem e-mail', 'ativo'), (6, 'Sem documento', 'ativo')");
		executar(s,
				"INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em) VALUES (2, 'Antiga Ltda', '11222333000181', 'a@x.example', now(), now())");
		executar(s,
				"INSERT INTO equipe.dados_cadastrais (cliente_id, versao, origem, alterado_por_tipo, criado_em, nome_legal, documento, email_fiscal) VALUES "
						+ "(2, 1, 'migracao', 'sistema', now(), 'Outra Razão', '52998224726', 'o@x.example'), "
						+ "(3, 1, 'migracao', 'sistema', now(), 'Velha', '1', 'v@x.example'), (3, 2, 'equipe', 'sistema', now(), 'Nova Ltda', '11222333000181', 'n@x.example'), "
						+ "(5, 1, 'migracao', 'sistema', now(), 'Incompleta Ltda', '11222333000181', NULL), (6, 1, 'migracao', 'sistema', now(), 'Sem Doc', '', 's@x.example')");
		assertThat(um(s, "SELECT count(*) FROM equipe.conta")).isEqualTo("1");

		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM equipe.conta WHERE cliente_id IN (2, 3)")).as("o 3 ganhou linha; o 2 já tinha").isEqualTo("2");
		assertThat(um(s, "SELECT concat_ws('|', razao_social, documento, '[' || email_cobranca || ']') FROM equipe.conta WHERE cliente_id = 3"))
				.as("da versão vigente").isEqualTo("Nova Ltda|11222333000181|[n@x.example]");
		assertThat(um(s, "SELECT concat_ws('|', razao_social, documento, email_cobranca) FROM equipe.conta WHERE cliente_id = 2")).as("a que existia fica")
				.isEqualTo("Antiga Ltda|11222333000181|a@x.example");
		assertThat(um(s, "SELECT count(*) FROM equipe.conta WHERE cliente_id = 4")).as("sem dados, sem conta").isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM equipe.conta WHERE cliente_id IN (5, 6)"))
				.as("versão incompleta (sem e-mail ou com documento vazio) não cria conta").isEqualTo("0");
	}
}
