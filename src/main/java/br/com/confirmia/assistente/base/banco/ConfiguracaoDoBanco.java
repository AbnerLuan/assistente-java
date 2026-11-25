package br.com.confirmia.assistente.base.banco;

import java.time.ZoneId;

import javax.sql.DataSource;

import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.cliente.ClienteNaConexao;

/**
 * O banco da aplicação (spec F1c): PostgreSQL, com o usuário <b>app</b> (sem ser dono do schema) e o schema aplicado na subida pelo Flyway
 * como o <b>dono</b>.
 * <ul>
 * <li>Pool de uma conexão só (D6): com uma instância, as travas de hoje continuam valendo e a concorrência não muda junto com o banco.</li>
 * <li>{@code stringtype=unspecified} e o fuso da sessão igual ao do {@code Clock} (D2, {@code assistente.fuso}): o texto de data sem fuso
 * que o código manda é lido pelo servidor como o mesmo instante.</li>
 * <li>A leitura volta ao formato de hoje pelo {@link AdaptadorDaBorda} (D3).</li>
 * <li>Por fora da borda, o {@link ClienteNaConexao} põe o cliente do contexto em cada conexão retirada (spec F2, D2). O pool do gravador de logs
 * (conexão própria, só {@code log_servidor}, global) não passa por ele.</li>
 * </ul>
 * O autoconfigure do Flyway do Boot não está no classpath: o Flyway roda aqui, num {@code BeanFactoryPostProcessor}, antes de qualquer bean
 * (o gravador de logs e o resto já encontram o schema). As chaves {@code spring.flyway.*} são desta classe: {@code enabled} (ligada em
 * produção; os testes aplicam o schema à mão), {@code user} e {@code password} (o dono) e {@code url} (padrão: a do datasource). Nenhuma
 * senha vai para log.
 */
@Configuration
public class ConfiguracaoDoBanco {

	/** A configuração do pool e da sessão, a mesma do pool da aplicação e dos de conexão própria (o gravador de logs). */
	public static void configurar(HikariDataSource pool, ZoneId fuso) {
		pool.setMaximumPoolSize(1);
		pool.setMinimumIdle(1);
		pool.addDataSourceProperty("stringtype", "unspecified");
		// A região vem de um ZoneId validado: só letras, dígitos e _ / + -
		pool.setConnectionInitSql("SET TIME ZONE '" + fuso.getId() + "'");
	}

	@Bean
	static BeanPostProcessor configuradorDoPoolEDaBorda(Environment ambiente) {
		ZoneId fuso = FusoDaInstalacao.de(ambiente);
		return new BeanPostProcessor() {
			@Override
			public Object postProcessBeforeInitialization(Object bean, String nome) {
				if (bean instanceof HikariDataSource pool) {
					configurar(pool, fuso);
				}
				return bean;
			}

			@Override
			public Object postProcessAfterInitialization(Object bean, String nome) {
				if (bean instanceof HikariDataSource pool) {
					return ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, fuso));
				}
				return bean;
			}
		};
	}

	@Bean
	static BeanFactoryPostProcessor migracaoDoSchemaNaSubida(Environment ambiente) {
		return fabrica -> {
			if (!ambiente.getProperty("spring.flyway.enabled", Boolean.class, false)) {
				return;
			}
			var dono = new PGSimpleDataSource();
			dono.setUrl(ambiente.getProperty("spring.flyway.url", ambiente.getRequiredProperty("spring.datasource.url")));
			dono.setUser(ambiente.getRequiredProperty("spring.flyway.user"));
			dono.setPassword(ambiente.getRequiredProperty("spring.flyway.password"));
			aplicarComoDono(dono, ambiente.getRequiredProperty("spring.datasource.username"));
		};
	}

	private static void aplicarComoDono(DataSource dono, String usuarioApp) {
		SchemaDoPostgres.aplicar(dono, usuarioApp);
	}
}
