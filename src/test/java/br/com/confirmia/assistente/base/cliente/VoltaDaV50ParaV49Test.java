package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG7 (DG7.8): a volta de 50 para a 49. A V50 só acrescenta tabelas novas que a imagem anterior não lê, colunas anuláveis ou com padrão e um CHECK que ganha um valor; a imagem anterior sobe
 * sobre o banco na V50 sem aplicar nada e valida. O elo {@code 50) echo 49} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV50ParaV49Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v50_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("49").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 50 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V50 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}
}
