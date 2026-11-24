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
 * CAF1a.8 (D4): o histórico do Python v1 saiu do código de produção. Nada de {@code HistoricoMigrado}, {@code foi_migrada},
 * {@code migracao_v1} nem {@code historico_migrado} em {@code src/main}, salvo onde o nome é o que se precisa pular: o migrador
 * ({@code base/banco/migracao}) e o comentário do V1 do Flyway, que dizem que essas tabelas e chaves NÃO vão para o PostgreSQL.
 */
class FimDoV1NoFonteTest {

	private static final Pattern DO_V1 = Pattern.compile("HistoricoMigrado|foi_migrada|foiMigrada|migracao_v1|historico_migrado");
	private static final Path MAIN = Path.of("src/main");

	@Test
	void caf1a_8_o_fonte_de_producao_nao_tem_o_historico_do_v1() throws IOException {
		var achados = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(MAIN)) {
			for (Path arquivo : arquivos.filter(Files::isRegularFile).toList()) {
				String caminho = arquivo.toString().replace(java.io.File.separatorChar, '/');
				if (caminho.contains("/base/banco/migracao/") || caminho.endsWith("/db/migration/V1__schema.sql") || caminho.contains("/static/")) {
					continue;
				}
				String texto = Files.readString(arquivo);
				var achou = DO_V1.matcher(texto);
				if (achou.find()) {
					achados.add(caminho + ": " + achou.group());
				}
			}
		}
		assertThat(achados).isEmpty();
	}

	@Test
	void caf1a_8_a_classe_do_historico_nao_existe_mais() {
		assertThat(Files.exists(Path.of("src/main/java/br/com/confirmia/assistente/conversas/HistoricoMigrado.java"))).isFalse();
		assertThat(Files.exists(Path.of("src/main/java/br/com/confirmia/assistente/conversas/MeuNumero.java"))).isTrue();
	}

	@Test
	void caf1a_8_o_migrador_ainda_nomeia_o_que_pula() throws IOException {
		String migrador = Files.readString(Path.of("src/main/java/br/com/confirmia/assistente/base/banco/migracao/MigradorDoSqlite.java"));
		assertThat(migrador).contains("\"historico_migrado\"").contains("\"schema_migracao\"").contains("\"migracao_v1\"");
	}
}
