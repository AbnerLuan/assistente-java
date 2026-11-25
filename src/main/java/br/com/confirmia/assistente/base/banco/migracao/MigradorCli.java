package br.com.confirmia.assistente.base.banco.migracao;

import static java.util.Objects.requireNonNull;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * A linha de comando do migrador (spec F1a), sem Spring e sem subir a aplicação:
 *
 * <pre>
 * java -cp assistente.jar -Dloader.main=br.com.confirmia.assistente.base.banco.migracao.MigradorCli \
 *     org.springframework.boot.loader.launch.PropertiesLauncher \
 *     --sqlite /dados/copia.db --url jdbc:postgresql://host:5432/assistente_pessoal --usuario assistente_pessoal_dono \
 *     --fuso UTC [--aplicar-schema --usuario-app assistente_pessoal_app]
 * </pre>
 *
 * A senha do dono do schema vem só da variável de ambiente {@code PG_MIGRADOR_SENHA} (nunca de argumento: apareceria na lista de processos).
 * {@code --aplicar-schema} roda antes o Flyway até a V3 (a V4 e a V5, cliente e RLS, rodam na subida da aplicação, F2) como o mesmo usuário. Imprime a conferência (contagens e hashes, sem conteúdo de
 * linha). Saída: 0 migrou e conferiu; 1 recusou ou falhou (nada gravado); 2 uso incorreto.
 */
public final class MigradorCli {

	static final String VARIAVEL_DA_SENHA = "PG_MIGRADOR_SENHA";
	private static final Set<String> COM_VALOR = Set.of("--sqlite", "--url", "--usuario", "--fuso", "--usuario-app");

	private MigradorCli() {
	}

	public static void main(String[] args) {
		System.exit(executar(args, System.getenv(VARIAVEL_DA_SENHA), System.out, System.err));
	}

	/** O que o {@code main} faz, com a saída e a senha injetadas (os testes não passam por System.exit nem pelo ambiente). */
	static int executar(String[] args, @Nullable String senha, PrintStream saida, PrintStream erro) {
		Map<String, String> opcoes = new HashMap<>();
		boolean aplicarSchema = false;
		for (int i = 0; i < args.length; i++) {
			if (args[i].equals("--aplicar-schema")) {
				aplicarSchema = true;
			}
			else if (COM_VALOR.contains(args[i]) && i + 1 < args.length) {
				opcoes.put(args[i], args[++i]);
			}
			else {
				erro.println("Argumento desconhecido ou sem valor na posição " + (i + 1));
				return 2;
			}
		}
		for (String obrigatoria : new String[]{"--sqlite", "--url", "--usuario", "--fuso"}) {
			if (!opcoes.containsKey(obrigatoria)) {
				erro.println("Falta " + obrigatoria + " (e a senha em " + VARIAVEL_DA_SENHA + ")");
				return 2;
			}
		}
		if (senha == null || senha.isEmpty()) {
			erro.println("Falta a senha do dono do schema na variável " + VARIAVEL_DA_SENHA);
			return 2;
		}
		if (aplicarSchema && !opcoes.containsKey("--usuario-app")) {
			erro.println("--aplicar-schema pede --usuario-app");
			return 2;
		}
		ZoneId fuso;
		try {
			fuso = ZoneId.of(requireNonNull(opcoes.get("--fuso")));
		}
		catch (DateTimeException invalido) {
			erro.println("Fuso inválido em --fuso");
			return 2;
		}
		var destino = new PGSimpleDataSource();
		destino.setUrl(requireNonNull(opcoes.get("--url")));
		destino.setUser(requireNonNull(opcoes.get("--usuario")));
		destino.setPassword(senha);
		try {
			if (aplicarSchema) {
				int aplicadas = SchemaDoPostgres.aplicarAte(destino, requireNonNull(opcoes.get("--usuario-app")), "3");
				saida.println("Schema: " + aplicadas + " migração(ões) do Flyway aplicada(s)");
			}
			var conferencia = MigradorDoSqlite.migrar(Path.of(requireNonNull(opcoes.get("--sqlite"))), destino, fuso);
			saida.print(conferencia.texto());
			saida.println("Migrado e conferido: " + conferencia.tabelas().size() + " tabelas, " + conferencia.totalDeLinhas() + " linhas");
			return 0;
		}
		catch (ErroDeMigracao falha) {
			erro.println("Migração recusada: " + falha.getMessage());
			return 1;
		}
		catch (RuntimeException inesperada) {
			// Só a classe: a mensagem de uma exceção do driver ou do Flyway pode citar valor da linha ou da conexão
			erro.println("Falha inesperada: " + inesperada.getClass().getName());
			return 1;
		}
	}
}
