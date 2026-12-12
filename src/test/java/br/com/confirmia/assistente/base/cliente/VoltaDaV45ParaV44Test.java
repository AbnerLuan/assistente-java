package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG2.16 (spec AG2): a volta de 45 para a 44. A V45 só acrescenta uma coluna nula e relaxa um CHECK; a imagem anterior sobe sobre o banco na V45 sem aplicar nada e valida. O elo
 * {@code 45) echo 44} e o rótulo da imagem são conferidos no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV45ParaV44Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v45_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("44").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 45 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V45 segue aplicada, e a V46 também").isEqualTo(UltimaMigracao.VERSAO);
	}
}
