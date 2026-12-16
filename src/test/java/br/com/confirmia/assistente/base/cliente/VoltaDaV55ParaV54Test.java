package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AS (CAAS.15): a volta de 55 para a anterior. A V55 só acrescenta colunas anuláveis, alarga um CHECK e substitui a função dos fatos pela mesma assinatura (a imagem anterior ignora a chave
 * nova do JSON); a imagem anterior sobe sobre o banco na V55 sem aplicar nada e valida. O elo {@code 55) echo 54} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV55ParaV54Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v55_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(UltimaMigracao.anteriorA(55))
				.placeholders(placeholders).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 55 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V55 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}
}
