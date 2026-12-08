package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec X lote 2 (DXL2.2): a volta de 51 para a 50. A V51 só acrescenta uma tabela nova que a imagem anterior não lê; a imagem anterior sobe
 * sobre o banco na V51 sem aplicar nada e valida. O elo {@code 51) echo 50} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV51ParaV50Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v51_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("50").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 51 e a 52 são de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V51 e a V52 seguem aplicadas").isEqualTo("52");
	}
}
