package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec X lote 4 (DXL4.14): a volta de 53 para a 52. A V53 só acrescenta colunas nulas que a imagem anterior não lê; a imagem anterior sobe sobre o banco na V53 sem aplicar nada e
 * valida. O elo {@code 53) echo 52} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV53ParaV52Test {

	/** A 52 é do lote 3; enquanto ela não está nesta árvore, a imagem anterior à V53 é a que termina na V51. */
	private static String anteriorA53() {
		return VoltaDaV53ParaV52Test.class.getResource("/db/migration/V52__acompanhado_ate.sql") != null ? "52" : "51";
	}

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v53_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(anteriorA53())
				.placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 53 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V53 e a V54 seguem aplicadas").isEqualTo(UltimaMigracao.VERSAO);
	}
}
