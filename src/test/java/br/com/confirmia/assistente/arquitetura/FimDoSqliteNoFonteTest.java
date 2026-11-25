package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * CAF1c.6: o que só existia por causa do SQLite saiu. Nada de {@code PragmasDoSqlite}, {@code TextoParaBanco}, {@code ConferenciaDoSchema},
 * {@code SemAcento}, {@code MEMORIA_DB}, {@code jdbc:sqlite} nem o driver {@code org.sqlite} fora do migrador ({@code base/banco/migracao}) e dos testes
 * dele, nem a conferência do schema v17 ({@code SCHEMA_ESPERADO}, {@code schema_migracao}) no fonte de produção.
 */
class FimDoSqliteNoFonteTest {

	private static final Pattern DO_SQLITE = Pattern
			.compile("PragmasDoSqlite|TextoParaBanco|ConferenciaDoSchema|\\bSemAcento\\b|MEMORIA_DB|jdbc:sqlite|org[.]sqlite|SQLiteDataSource|SCHEMA_ESPERADO");
	private static final Pattern SCHEMA_V17 = Pattern.compile("schema_migracao|sqlite_master|PRAGMA ");

	private static boolean doMigrador(String caminho) {
		// O migrador e seus testes; o schema v17 de referência; os dois testes que comparam o schema do Flyway com ele e com o SQL do SQLite
		// (SchemaDoPostgresTest, DialetoTest); o guarda do SQL portável e a lista de classes sem rota nova, que só citam os nomes; este teste.
		return caminho.contains("/base/banco/migracao/") || caminho.endsWith("/arquitetura/FimDoSqliteNoFonteTest.java")
				|| caminho.contains("/resources/migracao/") || caminho.endsWith("/base/banco/SchemaDoPostgresTest.java")
				|| caminho.endsWith("/base/banco/DialetoTest.java") || caminho.endsWith("/arquitetura/SqlPortavelTest.java")
				|| caminho.endsWith("/agentes/SemRotaNovaTest.java");
	}

	private static ArrayList<String> procurar(Path raiz, Pattern padrao, boolean comMigrador) throws IOException {
		var achados = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(raiz)) {
			for (Path arquivo : arquivos.filter(Files::isRegularFile).toList()) {
				String caminho = arquivo.toString().replace(java.io.File.separatorChar, '/');
				boolean binario = caminho.contains("/static/") || caminho.contains("/golden/") || caminho.contains("/tls/")
						|| caminho.contains("/archunit_store/");
				if (binario || (!comMigrador && doMigrador(caminho))) {
					continue;
				}
				var achou = padrao.matcher(Files.readString(arquivo));
				if (achou.find()) {
					achados.add(caminho + ": " + achou.group());
				}
			}
		}
		return achados;
	}

	@Test
	void caf1c_6_o_fonte_de_producao_so_fala_de_sqlite_no_migrador() throws IOException {
		assertThat(procurar(Path.of("src/main"), DO_SQLITE, false)).isEmpty();
		// o V1 do Flyway cita schema_migracao num comentário (a tabela que NÃO foi para o PostgreSQL) e não pode mudar (checksum)
		var achados = procurar(Path.of("src/main"), SCHEMA_V17, false);
		achados.removeIf(a -> a.contains("/db/migration/V1__schema.sql"));
		assertThat(achados).isEmpty();
	}

	@Test
	void caf1c_6_os_testes_so_falam_de_sqlite_no_migrador_e_nos_testes_dele() throws IOException {
		assertThat(procurar(Path.of("src/test"), DO_SQLITE, false)).isEmpty();
	}

	@Test
	void caf1c_6_as_classes_do_sqlite_nao_existem_mais() {
		for (String classe : new String[]{"base/banco/PragmasDoSqlite", "base/banco/ConferenciaDoSchema", "base/banco/SemAcento",
				"base/banco/TextoParaBanco"}) {
			assertThat(Files.exists(Path.of("src/main/java/br/com/confirmia/assistente/" + classe + ".java"))).as(classe).isFalse();
		}
		// o schema v17 do SQLite virou referência só do migrador
		assertThat(Files.exists(Path.of("src/test/resources/banco/schema.sql"))).isFalse();
		assertThat(Files.exists(Path.of("src/test/resources/migracao/schema.sql"))).isTrue();
	}
}
