package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec U5 (U9): a volta de 42 para a anterior. A V42 só acrescenta uma coluna anulável em equipe.resumo_do_cliente (sem_resposta_agora); a imagem anterior sobe sobre o banco na V42 sem aplicar nada e valida.
 * O elo {@code 42) echo 41} e o rótulo da imagem são conferidos
 * no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV42ParaV41Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v42_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 42)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 42 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V42 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}
}
