package br.com.confirmia.assistente.base.banco;

import java.sql.Connection;
import java.sql.SQLException;
import java.text.Normalizer;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.sqlite.Function;
import org.sqlite.SQLiteConnection;

import com.ibm.icu.lang.UCharacter;

/**
 * A função SQLite {@code sem_acento} (db.py:54-61 e :76), registrada em toda conexão do pool, sem DDL: NFKD, sem os
 * caracteres de classe combinatória diferente de 0 e {@code casefold()} completo (ß vira ss, ﬁ vira fi). O JDK não tem o
 * casefold nem a classe combinatória; o ICU4J tem os dois (a versão do Unicode do ICU pode passar a do Python: divergência
 * aceita, como a D4 da spec 06). Valor que não é texto devolve NULL.
 */
public final class SemAcento {

	private static final Logger log = LoggerFactory.getLogger(SemAcento.class);
	private static final int SQLITE_TEXT = 3;

	private SemAcento() {
	}

	/** Para buscar sem diferenciar maiúsculas nem acentos ("sao paulo" acha "São Paulo"). */
	public static String de(String texto) {
		String decomposto = Normalizer.normalize(texto, Normalizer.Form.NFKD);
		var sem = new StringBuilder(decomposto.length());
		decomposto.codePoints().forEach(c -> {
			if (UCharacter.getCombiningClass(c) == 0) {
				sem.appendCodePoint(c);
			}
		});
		return UCharacter.foldCase(sem.toString(), UCharacter.FOLD_CASE_DEFAULT);
	}

	private static final class FuncaoSemAcento extends Function {

		@Override
		protected void xFunc() throws SQLException {
			if (args() != 1 || value_type(0) != SQLITE_TEXT) {
				result();
				return;
			}
			String texto = value_text(0);
			if (texto == null) {
				result();
				return;
			}
			result(de(texto));
		}
	}

	/** Registra a função em cada conexão que o pool entrega (idempotente; cada conexão física é registrada uma vez). */
	static final class DataSourceComFuncoes extends DelegatingDataSource implements AutoCloseable {

		private final Map<SQLiteConnection, Boolean> registradas = Collections.synchronizedMap(new WeakHashMap<>());

		DataSourceComFuncoes(DataSource destino) {
			super(destino);
		}

		@Override
		public Connection getConnection() throws SQLException {
			return registrar(super.getConnection());
		}

		@Override
		public Connection getConnection(String usuario, String senha) throws SQLException {
			return registrar(super.getConnection(usuario, senha));
		}

		private Connection registrar(Connection conexao) throws SQLException {
			try {
				SQLiteConnection fisica = conexao.unwrap(SQLiteConnection.class);
				if (registradas.putIfAbsent(fisica, Boolean.TRUE) == null) {
					Function.create(fisica, "sem_acento", new FuncaoSemAcento(), 1, Function.FLAG_DETERMINISTIC);
				}
			}
			catch (SQLException | RuntimeException falha) {
				conexao.close();
				throw falha;
			}
			return conexao;
		}

		@Override
		public void close() throws Exception {
			if (getTargetDataSource() instanceof AutoCloseable fechavel) {
				fechavel.close();
			}
		}
	}

	@Configuration
	static class Registro {

		@Bean
		static BeanPostProcessor registradorDeFuncoesDoSqlite() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String nome) {
					if (bean instanceof DataSource fonte && !(bean instanceof DataSourceComFuncoes)) {
						log.debug("sem_acento registrada nas conexões de {}", nome);
						return new DataSourceComFuncoes(fonte);
					}
					return bean;
				}
			};
		}
	}
}
