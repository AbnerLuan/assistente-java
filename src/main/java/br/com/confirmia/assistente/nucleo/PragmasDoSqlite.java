package br.com.confirmia.assistente.nucleo;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.zaxxer.hikari.HikariDataSource;

/**
 * As pragmas de toda conexão, iguais às do db.conectar() do Python (db.py:72-74): journal_mode=WAL, busy_timeout=5000
 * e foreign_keys=ON. Entram como propriedades do sqlite-jdbc, aplicadas ao abrir cada conexão do pool, e valem
 * qualquer que seja a URL (o application.properties dos testes não as traz).
 */
@Configuration
class PragmasDoSqlite {

	@Bean
	static BeanPostProcessor aplicadorDePragmas() {
		return new BeanPostProcessor() {
			@Override
			public Object postProcessBeforeInitialization(Object bean, String nome) {
				if (bean instanceof HikariDataSource pool) {
					// Uma conexão só (D4): várias no cache compartilhado dariam "table is locked"; quem serializa é o pool
					pool.setMaximumPoolSize(1);
					pool.setMinimumIdle(1);
					pool.addDataSourceProperty("journal_mode", "WAL");
					pool.addDataSourceProperty("busy_timeout", "5000");
					pool.addDataSourceProperty("foreign_keys", "true");
				}
				return bean;
			}
		};
	}
}
