package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG1.19 (spec AG1): a volta de 44 para a anterior. A V44 só acrescenta a extensão e as tabelas da agenda; a imagem anterior sobe sobre o banco na V44 sem aplicar nada e valida. O elo
 * {@code 44) echo 43} e o rótulo da imagem são conferidos no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV44ParaV43Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v44_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 44)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 44 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V44 e a V45 seguem aplicadas").isEqualTo(UltimaMigracao.VERSAO);
	}
}
