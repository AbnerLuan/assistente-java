package br.com.confirmia.assistente.base.banco.migracao;

import java.util.Map;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.jspecify.annotations.Nullable;

/**
 * Aplica o schema do PostgreSQL ({@code db/migration}, spec F1a) com o Flyway, como o DONO do schema. Só os testes e o migrador
 * chamam: a aplicação não roda o Flyway até a F1c ({@code spring.flyway.enabled=false}). {@code usuarioApp} é o usuário da aplicação,
 * que a V2 recebe como placeholder e a quem dá os GRANT.
 */
public final class SchemaDoPostgres {

	/** O papel dono das funções de resolução do cliente (V6, F2b): NOLOGIN BYPASSRLS, criado como superusuário pelo postgres-assistente.sh. */
	public static final String PAPEL_RESOLVEDOR = "assistente_resolvedor";

	private static final Pattern NOME_DE_USUARIO = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

	private SchemaDoPostgres() {
	}

	/** Aplica as migrações pendentes; devolve quantas rodaram. */
	public static int aplicar(DataSource comoDono, String usuarioApp) {
		return aplicarAte(comoDono, usuarioApp, null);
	}

	/**
	 * Aplica as pendentes até a versão {@code ate} (inclusive; {@code null} = todas). O migrador do SQLite aplica só até a V3 (spec F2, D13): o
	 * dado entra antes do coluna do cliente e do RLS, e a V4 e a V5 rodam na subida da aplicação (o backfill põe tudo no cliente 1).
	 */
	public static int aplicarAte(DataSource comoDono, String usuarioApp, @Nullable String ate) {
		// O nome entra no SQL da V2 como identificador: só minúsculas, dígitos e _
		if (!NOME_DE_USUARIO.matcher(usuarioApp).matches()) {
			throw new IllegalArgumentException("Nome de usuário da aplicação inválido");
		}
		var configuracao = Flyway.configure().dataSource(comoDono).locations("classpath:db/migration")
				.placeholders(Map.of("usuario_app", usuarioApp, "usuario_resolvedor", PAPEL_RESOLVEDOR));
		if (ate != null) {
			configuracao.target(ate);
		}
		return configuracao.load().migrate().migrationsExecuted;
	}
}
