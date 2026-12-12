package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG4 (DG4.8): a volta de 47 para a 46. A V47 só acrescenta colunas anuláveis ou com padrão, valores a um CHECK e uma tabela nova que a imagem anterior não lê; a imagem anterior
 * sobe sobre o banco na V47 sem aplicar nada e valida. O elo {@code 47) echo 46} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV47ParaV46Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v47_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("46").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 47 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V47 segue aplicada, e a V48 também").isEqualTo(UltimaMigracao.VERSAO);
	}
}
