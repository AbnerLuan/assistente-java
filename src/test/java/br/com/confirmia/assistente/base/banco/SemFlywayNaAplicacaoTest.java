package br.com.confirmia.assistente.base.banco;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import br.com.confirmia.assistente.TesteDeIntegracao;

/**
 * Spec F1a, D7 e a regra "produção só muda o v1": o Flyway e o driver do PostgreSQL estão no classpath, mas a aplicação sobe só no SQLite, sem
 * Flyway nem DataSource do PostgreSQL. O Flyway roda nos testes de schema e no migrador.
 */
class SemFlywayNaAplicacaoTest extends TesteDeIntegracao {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void d7_a_aplicacao_sobe_sem_nenhum_flyway_e_com_o_datasource_do_sqlite() {
		assertThat(contexto.getBeanNamesForType(Flyway.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(javax.sql.DataSource.class)).hasSize(1);
		assertThat(contexto.getBeansOfType(javax.sql.DataSource.class).values().iterator().next().toString()).doesNotContain("postgresql");
		assertThat(contexto.getEnvironment().getProperty("spring.datasource.url", "")).startsWith("jdbc:sqlite:");
	}

	@Test
	void d7_o_application_properties_de_producao_desliga_o_flyway() throws IOException {
		var propriedades = Files.readAllLines(Path.of("src/main/resources/application.properties"));
		assertThat(propriedades).contains("spring.flyway.enabled=false");
		assertThat(propriedades).noneMatch(l -> l.startsWith("spring.datasource.url=") && l.contains("postgresql"));
	}

	@Test
	void d7_o_schema_do_flyway_nao_e_o_que_a_conferencia_da_subida_le() {
		// a aplicação ainda exige o schema v17 do SQLite (ConferenciaDoSchema); o Flyway não a substitui nesta spec
		assertThat(ConferenciaDoSchema.VERSAO_DO_SCHEMA).isEqualTo(17);
	}
}
