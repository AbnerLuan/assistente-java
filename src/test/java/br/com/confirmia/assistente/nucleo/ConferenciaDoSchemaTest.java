package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sqlite.SQLiteDataSource;

/**
 * Spec 18b, D4 (CA18.8): a conferência da versão do schema. Bancos sintéticos em arquivo temporário nas versões 16, 17 e 18 e sem a
 * tabela {@code schema_migracao}; o SHA-256 do arquivo antes e depois prova que a recusa não escreve (nem em {@code log_servidor}).
 *
 * <p>
 * Interface de producao esperada: {@code nucleo/ConferenciaDoSchema.conferir(DataSource)}, que lanca {@link IllegalStateException}
 * com a mensagem da D4 quando a versao do banco nao e a 17.
 */
class ConferenciaDoSchemaTest {

	private static final String MENOR = "Schema na versão %d, o Java espera 17: o Java não migra, e o schema de produção está congelado na 17 (DD9 da 18c)";

	@TempDir
	Path pasta;

	private SQLiteDataSource banco(Integer maiorVersao) throws Exception {
		Path arquivo = pasta.resolve("memoria-" + System.nanoTime() + ".db");
		var ds = new SQLiteDataSource();
		ds.setUrl("jdbc:sqlite:" + arquivo);
		try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE log_servidor (id INTEGER PRIMARY KEY, criado_em TEXT NOT NULL, nivel TEXT NOT NULL, origem TEXT NOT NULL, "
					+ "mensagem TEXT NOT NULL, traceback TEXT)");
			if (maiorVersao != null) {
				s.execute("CREATE TABLE schema_migracao (versao INTEGER PRIMARY KEY, nome TEXT NOT NULL, aplicada_em TEXT NOT NULL)");
				for (int v = 1; v <= maiorVersao; v++) {
					s.execute("INSERT INTO schema_migracao VALUES (" + v + ", 'm" + v + "', '2026-10-01T00:00:00')");
				}
			}
		}
		return ds;
	}

	private static Path arquivoDe(SQLiteDataSource ds) {
		return Path.of(ds.getUrl().substring("jdbc:sqlite:".length()));
	}

	private static String sha(Path arquivo) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(arquivo)));
	}

	@Test
	void ca18_8_banco_na_versao_17_sobe() throws Exception {
		var ds = banco(17);
		String antes = sha(arquivoDe(ds));
		ConferenciaDoSchema.conferir(ds);
		assertThat(sha(arquivoDe(ds))).as("conferir nunca escreve").isEqualTo(antes);
	}

	@ParameterizedTest
	@ValueSource(ints = { 16, 15, 1 })
	void ca18_8_versao_menor_recusa_com_a_mensagem_e_o_arquivo_fica_igual(int versao) throws Exception {
		var ds = banco(versao);
		String antes = sha(arquivoDe(ds));
		assertThatThrownBy(() -> ConferenciaDoSchema.conferir(ds)).isInstanceOf(IllegalStateException.class)
			.hasMessage(MENOR.formatted(versao));
		assertThat(sha(arquivoDe(ds))).isEqualTo(antes);
	}

	@ParameterizedTest
	@ValueSource(ints = { 18, 19, 100 })
	void ca18_8_versao_maior_recusa_com_o_texto_do_python_e_o_arquivo_fica_igual(int versao) throws Exception {
		var ds = banco(versao);
		String antes = sha(arquivoDe(ds));
		assertThatThrownBy(() -> ConferenciaDoSchema.conferir(ds)).isInstanceOf(IllegalStateException.class)
			.hasMessage("Banco mais novo que o código (versão " + versao + ", o Java conhece até 17)");
		assertThat(sha(arquivoDe(ds))).isEqualTo(antes);
	}

	@Test
	void ca18_8_sem_a_tabela_schema_migracao_recusa_sem_escrever() throws Exception {
		var ds = banco(null);
		String antes = sha(arquivoDe(ds));
		assertThatThrownBy(() -> ConferenciaDoSchema.conferir(ds)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("o Java espera 17").hasMessageContaining("DD9 da 18c");
		assertThat(sha(arquivoDe(ds))).isEqualTo(antes);
	}

	@Test
	void ca18_8_tabela_schema_migracao_vazia_conta_como_versao_menor() throws Exception {
		var ds = banco(0);
		assertThatThrownBy(() -> ConferenciaDoSchema.conferir(ds)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("o Java espera 17");
	}

	@Test
	void ca18_8_a_conferencia_nao_deixa_arquivo_de_wal_nem_de_journal_ao_lado_do_banco() throws Exception {
		var ds = banco(17);
		ConferenciaDoSchema.conferir(ds);
		try (var arquivos = Files.list(pasta)) {
			assertThat(arquivos.map(p -> p.getFileName().toString())).noneMatch(n -> n.endsWith("-wal") || n.endsWith("-journal"));
		}
	}

	@Test
	void ca18_8_versao_do_schema_e_a_maior_do_schema_python_sql() throws IOException {
		String sql;
		try (var in = getClass().getResourceAsStream("/banco/schema-python.sql")) {
			sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		int maior = 0;
		// o schema gerado nao traz as linhas de schema_migracao: a versao vem do cabecalho ("versão 17") ou dos INSERTs, se houver
		Matcher cabecalho = Pattern.compile("(?m)^-- .*vers[ãa]o (\\d+)").matcher(sql);
		if (cabecalho.find()) {
			maior = Integer.parseInt(cabecalho.group(1));
		}
		Matcher inserts = Pattern.compile("(?i)INSERT INTO schema_migracao[^;]*?VALUES\\s*\\(\\s*(\\d+)").matcher(sql);
		while (inserts.find()) {
			maior = Math.max(maior, Integer.parseInt(inserts.group(1)));
		}
		assertThat(maior).as("versao encontrada no schema-python.sql").isPositive();
		assertThat(ConferenciaDoSchema.VERSAO_DO_SCHEMA).isEqualTo(maior).isEqualTo(17);
	}
}
