package br.com.confirmia.assistente.nucleo;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.sqlite.SQLiteDataSource;

/**
 * Recusa a subida se o schema do banco não está na versão que o Java conhece (spec 18b, D4). O Java nunca migra (garantia 2): o
 * schema de produção está congelado na 17. Só lê; a recusa não escreve nem em log_servidor.
 */
public final class ConferenciaDoSchema {

	public static final int VERSAO_DO_SCHEMA = 17;

	private ConferenciaDoSchema() {
	}

	/** Lança IllegalStateException (com a mensagem da D4) se a versão do banco não é a esperada. Nunca escreve. */
	public static void conferir(DataSource dados) {
		int versao = 0;
		try (Connection conexao = dados.getConnection(); Statement s = conexao.createStatement()) {
			try (ResultSet tabela = s.executeQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'schema_migracao'")) {
				if (tabela.next()) {
					try (ResultSet maior = s.executeQuery("SELECT max(versao) FROM schema_migracao")) {
						versao = maior.next() ? maior.getInt(1) : 0;
					}
				}
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não foi possível ler a versão do schema do banco: " + erro.getMessage(), erro);
		}
		if (versao > VERSAO_DO_SCHEMA) {
			throw new IllegalStateException("Banco mais novo que o código (versão " + versao + ", o Java conhece até " + VERSAO_DO_SCHEMA + ")");
		}
		if (versao < VERSAO_DO_SCHEMA) {
			throw new IllegalStateException("Schema na versão " + versao + ", o Java espera " + VERSAO_DO_SCHEMA
					+ ": o Java não migra, e o schema de produção está congelado na 17 (DD9 da 18c)");
		}
	}

	/**
	 * Roda antes de qualquer bean (um BeanFactoryPostProcessor), com uma conexão só de leitura própria: o pool e o gravador de logs
	 * ainda não existem. Em produção a chave {@code assistente.schema.conferir} vem ligada; os testes, com o próprio
	 * application.properties, não a trazem (o schema-python.sql não tem as linhas de schema_migracao).
	 */
	@Configuration
	static class NaSubida {

		@Bean
		static BeanFactoryPostProcessor conferenciaDoSchemaNaSubida(Environment ambiente) {
			return fabrica -> {
				if (ambiente.getProperty("assistente.schema.conferir", Boolean.class, false)) {
					var dados = new SQLiteDataSource();
					dados.setUrl(ambiente.getRequiredProperty("spring.datasource.url"));
					dados.setReadOnly(true);
					conferir(dados);
				}
			};
		}
	}
}
