package br.com.confirmia.assistente.base.banco.migracao;

import java.util.Map;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;

/**
 * Aplica o schema do PostgreSQL ({@code db/migration}, spec F1a) com o Flyway, como o DONO do schema. Só os testes e o migrador
 * chamam: a aplicação não roda o Flyway até a F1c ({@code spring.flyway.enabled=false}). {@code usuarioApp} é o usuário da aplicação,
 * que a V2 recebe como placeholder e a quem dá os GRANT.
 */
public final class SchemaDoPostgres {

	private static final Pattern NOME_DE_USUARIO = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

	private SchemaDoPostgres() {
	}

	/** Aplica as migrações pendentes; devolve quantas rodaram. */
	public static int aplicar(DataSource comoDono, String usuarioApp) {
		// O nome entra no SQL da V2 como identificador: só minúsculas, dígitos e _
		if (!NOME_DE_USUARIO.matcher(usuarioApp).matches()) {
			throw new IllegalArgumentException("Nome de usuário da aplicação inválido");
		}
		return Flyway.configure().dataSource(comoDono).locations("classpath:db/migration").placeholders(Map.of("usuario_app", usuarioApp))
				.load().migrate().migrationsExecuted;
	}
}
