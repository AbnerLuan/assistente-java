package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec X lote 6 (CAX20.10): a volta de 54 para a anterior. A V54 só acrescenta uma coluna com padrão, uma tabela da camada da equipe e substitui duas funções pela mesma assinatura (a imagem
 * anterior ignora a chave nova do JSON); a imagem anterior sobe sobre o banco na V54 sem aplicar nada e valida. A imagem anterior é a da maior migração abaixo da 54 que está na árvore (a 53 e a
 * 52 são de outros PRs: enquanto não entram, é a 51), então o teste vale com ou sem elas. O elo {@code 54) echo 53} e o rótulo da imagem são conferidos em {@code test_flyway_no_rollback.py}.
 */
class VoltaDaV54ParaV53Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v54_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(UltimaMigracao.anteriorA(54))
				.placeholders(placeholders).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 54 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V54 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}
}
