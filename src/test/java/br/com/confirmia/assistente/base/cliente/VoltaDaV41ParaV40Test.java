package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec O7: a volta de 41 para a anterior. A V41 só acrescenta uma coluna anulável em equipe.plano (o preço do número adicional); a imagem anterior sobe sobre o banco na V41 sem aplicar nada e valida.
 * O elo {@code 41) echo 40} e o rótulo da imagem são conferidos
 * no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV41ParaV40Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v41_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 41)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 41 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V41 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}
}
