package br.com.confirmia.assistente.base.banco;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.TesteDeIntegracao;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF1c.3 (o {@code Clock} e a sessão do banco usam o mesmo fuso, {@code assistente.fuso}) e CAF1c.7 (a aplicação conecta como APP; o Flyway
 * roda como DONO na subida; nenhuma senha em log).
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "assistente.fuso=Pacific/Kiritimati")
class FusoEBancoDaAplicacaoTest extends TesteDeIntegracao {

	@Autowired
	private Clock relogio;
	@Autowired
	private JdbcClient jdbc;

	@Test
	void caf1c_3_o_clock_e_a_sessao_do_banco_usam_o_fuso_configurado_e_nao_o_da_jvm() {
		ZoneId configurado = ZoneId.of("Pacific/Kiritimati");
		assertThat(ZoneId.systemDefault()).as("o teste só vale com um fuso diferente do da JVM").isNotEqualTo(configurado);
		assertThat(relogio.getZone()).isEqualTo(configurado);
		assertThat(jdbc.sql("SELECT current_setting('TimeZone')").query(String.class).single()).isEqualTo("Pacific/Kiritimati");
		// o texto sem fuso que o código grava vale no fuso da sessão: 10h em Kiritimati (UTC+14) são 20h do dia anterior em UTC
		assertThat(jdbc.sql("SELECT to_char('2026-10-12T10:00:00'::timestamptz AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS')").query(String.class).single())
				.isEqualTo("2026-10-11T20:00:00");
	}

	@Test
	void caf1c_7_a_aplicacao_conecta_como_app_e_nao_e_dona_do_schema() {
		assertThat(jdbc.sql("SELECT current_user").query(String.class).single()).isEqualTo(PostgresDeTeste.APP);
		assertThat(
				jdbc.sql("SELECT DISTINCT tableowner FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'").query(String.class)
						.list())
				.containsExactly(PostgresDeTeste.DONO);
		// a aplicação não cria nem apaga tabela, nem esvazia (sem CREATE/DROP/TRUNCATE)
		assertThatThrownBy(() -> jdbc.sql("CREATE TABLE intrusa (x int)").update()).rootCause().hasMessageContaining("permission denied");
		assertThatThrownBy(() -> jdbc.sql("DROP TABLE numero").update()).rootCause().hasMessageContaining("must be owner");
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE numero").update()).rootCause().hasMessageContaining("permission denied");
		assertThatThrownBy(() -> jdbc.sql("SELECT * FROM flyway_schema_history").query().listOfRows()).rootCause().hasMessageContaining("permission denied");
	}

	@Test
	void caf1c_3_fuso_invalido_derruba_a_subida_sem_citar_o_valor() {
		var ambiente = new MockEnvironment().withProperty(FusoDaInstalacao.CHAVE, "Marte/Olympus");
		assertThatThrownBy(() -> FusoDaInstalacao.de(ambiente)).isInstanceOf(IllegalStateException.class).hasMessageNotContaining("Olympus");
		// deslocamento fixo é lido ao contrário pelo PostgreSQL: só nome de região
		assertThatThrownBy(() -> FusoDaInstalacao.de(new MockEnvironment().withProperty(FusoDaInstalacao.CHAVE, "+03:00")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void caf1c_3_sem_a_chave_o_fuso_e_o_da_jvm_como_hoje() {
		assertThat(FusoDaInstalacao.de(new MockEnvironment())).isEqualTo(ZoneId.systemDefault());
		assertThat(FusoDaInstalacao.de(new MockEnvironment().withProperty(FusoDaInstalacao.CHAVE, "  "))).isEqualTo(ZoneId.systemDefault());
		assertThat(FusoDaInstalacao.de(new MockEnvironment().withProperty(FusoDaInstalacao.CHAVE, "UTC"))).isEqualTo(ZoneId.of("UTC"));
	}

	/**
	 * Sobe a aplicação num banco vazio, só com o dono do schema criado: o Flyway roda na subida como DONO (spring.flyway.user), a aplicação
	 * conecta como APP, o histórico do Flyway é do dono, e nenhuma das duas senhas vai para o log.
	 */
	@Test
	void caf1c_7_o_flyway_roda_na_subida_como_dono_e_nenhuma_senha_vai_para_o_log(CapturedOutput saida) throws Exception {
		var banco = PostgresDeTeste.vazio();
		var contexto = new SpringApplicationBuilder(AssistenteApplication.class).profiles("test").web(WebApplicationType.SERVLET)
				.run("--spring.datasource.url=" + banco.url(), "--spring.datasource.username=" + PostgresDeTeste.APP,
						"--spring.datasource.password=" + banco.senhaDaApp(), "--spring.flyway.enabled=true", "--spring.flyway.user=" + PostgresDeTeste.DONO,
						"--spring.flyway.password=" + banco.senhaDoDono(), "--spring.main.banner-mode=off", "--server.port=0",
						"--assistente.lembretes.tarefas-de-fundo=false");
		try {
			var jdbcDaSubida = contexto.getBean(JdbcClient.class);
			// F2a: toda retirada de conexão da aplicação tem cliente no contexto
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				assertThat(jdbcDaSubida.sql("SELECT current_user").query(String.class).single()).isEqualTo(PostgresDeTeste.APP);
				assertThat(jdbcDaSubida.sql("SELECT count(*) FROM numero").query(Long.class).single()).isZero();
			});
			try (var c = banco.comoDono().getConnection(); var s = c.createStatement();
					var rs = s.executeQuery(
							"SELECT count(*), min(installed_by), max(installed_by), max(version::int) FROM flyway_schema_history WHERE success")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(12);
				assertThat(rs.getString(2)).isEqualTo(PostgresDeTeste.DONO);
				assertThat(rs.getString(3)).isEqualTo(PostgresDeTeste.DONO);
				assertThat(rs.getString(4)).isEqualTo("12");
				assertThat(rs.getLong(1)).isEqualTo(11);
				assertThat(rs.getString(2)).isEqualTo(PostgresDeTeste.DONO);
				assertThat(rs.getString(3)).isEqualTo(PostgresDeTeste.DONO);
				assertThat(rs.getString(4)).isEqualTo("13");
			}
		}
		finally {
			contexto.close();
		}
		assertThat(saida.getAll()).doesNotContain(banco.senhaDaApp()).doesNotContain(banco.senhaDoDono());
	}
}
