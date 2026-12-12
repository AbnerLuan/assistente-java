package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG3.17 (spec AG3): a volta de 46 para a 45. A V46 só acrescenta linhas em {@code painel_permissao} (função que a imagem anterior ignora); a imagem anterior sobe sobre o banco na V46 sem aplicar
 * nada e valida. O elo {@code 46) echo 45} e o rótulo da imagem são conferidos no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV46ParaV45Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v46_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("45").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 46 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V46 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}
}
