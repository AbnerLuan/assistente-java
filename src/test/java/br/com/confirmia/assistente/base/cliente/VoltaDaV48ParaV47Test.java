package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG5 (DG5.2): a volta de 48 para a 47. A V48 só acrescenta tabelas novas que a imagem anterior não lê, colunas anuláveis ou com padrão e uma linha de regras da agenda; a imagem anterior
 * sobe sobre o banco na V48 sem aplicar nada e valida. O elo {@code 48) echo 47} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV48ParaV47Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v48_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("47").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 48 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V48 segue aplicada, e a V49 e a V50 também").isEqualTo(UltimaMigracao.VERSAO);
	}
}
