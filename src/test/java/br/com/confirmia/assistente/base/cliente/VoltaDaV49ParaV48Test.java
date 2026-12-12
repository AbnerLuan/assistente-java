package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec AG6 (DG6.11): a volta de 49 para a 48. A V49 só acrescenta uma tabela nova que a imagem anterior não lê, colunas anuláveis ou com padrão, um índice e uma linha de regras da agenda; a
 * imagem anterior sobe sobre o banco na V49 sem aplicar nada e valida. O elo {@code 49) echo 48} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV49ParaV48Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v49_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("48").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 49 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V49 segue aplicada, e a V50 também").isEqualTo(UltimaMigracao.VERSAO);
	}
}
