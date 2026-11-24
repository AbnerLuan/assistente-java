package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Spec F1b, CAF1b.1 (Escopo 5): o SQL de {@code src/main} fica no subconjunto que o SQLite e o PostgreSQL executam com o mesmo resultado.
 * Nada de {@code INSERT OR}, {@code last_insert_rowid}, {@code total(}, {@code IS ?}/{@code IS NOT ?}, {@code sum} de comparação,
 * {@code LIMIT -1}, {@code = 1}/{@code = 0} em coluna booleana, {@code ? 1 : 0} ao lado do JDBC nem {@code getInt(...) != 0}.
 * Fora da varredura: {@code base/banco/migracao/} (lê o SQLite de propósito) e as classes que a D2 deixa para a F1c
 * ({@code GravadorDeLogs}, {@code RegistroDoServidor}, {@code ConferenciaDoSchema}, {@code PragmasDoSqlite}).
 */
class SqlPortavelTest {

	private static final Path MAIN = Path.of("src/main/java");
	private static final List<String> FORA = List.of("/base/banco/migracao/", "/GravadorDeLogs.java", "/RegistroDoServidor.java",
			"/ConferenciaDoSchema.java", "/PragmasDoSqlite.java");
	private static final String BOOLEANAS = "ativo|principal|autorizada|responder_sempre|cancelado|permite_rede_interna|trocar_senha";

	/** Dentro dos literais de texto (o SQL). */
	private static final List<Regra> NO_SQL = List.of(
			new Regra("INSERT OR (use ON CONFLICT)", Pattern.compile("\\bINSERT\\s+OR\\s", Pattern.CASE_INSENSITIVE)),
			new Regra("last_insert_rowid (use RETURNING id)", Pattern.compile("last_insert_rowid", Pattern.CASE_INSENSITIVE)),
			new Regra("total( (use SqlPortavel.somaReal)", Pattern.compile("\\btotal\\s*\\(", Pattern.CASE_INSENSITIVE)),
			new Regra("IS ? / IS NOT ? (use IS [NOT] DISTINCT FROM)", Pattern.compile("\\bIS\\s+(NOT\\s+)?\\?", Pattern.CASE_INSENSITIVE)),
			new Regra("sum de comparação (use sum(CASE WHEN ... THEN 1 ELSE 0 END))",
					Pattern.compile("\\bsum\\s*\\(\\s*[\\w.]+\\s*(=|!=|<>|<=|>=|<|>)", Pattern.CASE_INSENSITIVE)),
			new Regra("sum de coluna booleana", Pattern.compile("\\bsum\\s*\\(\\s*(\\w+\\.)?(" + BOOLEANAS + ")\\s*\\)", Pattern.CASE_INSENSITIVE)),
			new Regra("LIMIT -1 (monte a consulta sem LIMIT)", Pattern.compile("\\bLIMIT\\s+-\\s*1\\b", Pattern.CASE_INSENSITIVE)),
			new Regra("coluna booleana = 0/1 (use a coluna, NOT, TRUE ou FALSE)",
					Pattern.compile("\\b(" + BOOLEANAS + ")\\s*=\\s*[01]\\b", Pattern.CASE_INSENSITIVE)));

	/** No código Java, fora de literal e de comentário. */
	private static final List<Regra> NO_CODIGO = List.of(
			new Regra("getInt/getLong != 0 (use rs.getBoolean)", Pattern.compile("\\.get(Int|Long)\\s*\\([^)]*\\)\\s*!=\\s*0\\b")),
			new Regra("instanceof Number ... != 0 (use BooleanoDoBanco.de)",
					Pattern.compile("instanceof\\s+Number\\s+\\w+\\s*&&\\s*\\w+\\.longValue\\(\\)\\s*!=\\s*0")));

	/** {@code ? 1 : 0} só vale ao lado do JDBC (em outro arquivo é aritmética comum). */
	private static final Regra UM_ZERO = new Regra("? 1 : 0 (passe o boolean)", Pattern.compile("\\?\\s*1\\s*:\\s*0\\b"));

	record Regra(String nome, Pattern padrao) {
	}

	/** O texto de um arquivo Java separado em literais de texto e código (sem comentário). */
	record Partes(String literais, String codigo) {
	}

	static Partes separar(String fonte) {
		var literais = new StringBuilder();
		var codigo = new StringBuilder();
		int i = 0;
		int n = fonte.length();
		while (i < n) {
			char c = fonte.charAt(i);
			if (fonte.startsWith("//", i)) {
				while (i < n && fonte.charAt(i) != '\n') {
					i++;
				}
			}
			else if (fonte.startsWith("/*", i)) {
				int fim = fonte.indexOf("*/", i + 2);
				i = fim < 0 ? n : fim + 2;
			}
			else if (fonte.startsWith("\"\"\"", i)) {
				int fim = fonte.indexOf("\"\"\"", i + 3);
				fim = fim < 0 ? n : fim;
				literais.append(fonte, i + 3, fim).append('\n');
				i = Math.min(n, fim + 3);
			}
			else if (c == '"') {
				int j = i + 1;
				while (j < n && fonte.charAt(j) != '"') {
					j += fonte.charAt(j) == '\\' ? 2 : 1;
				}
				literais.append(fonte, i + 1, Math.min(j, n)).append('\n');
				codigo.append("\"\"");
				i = j + 1;
			}
			else if (c == '\'') {
				int j = i + 1;
				while (j < n && fonte.charAt(j) != '\'') {
					j += fonte.charAt(j) == '\\' ? 2 : 1;
				}
				codigo.append("' '");
				i = j + 1;
			}
			else {
				codigo.append(c);
				i++;
			}
		}
		return new Partes(literais.toString(), codigo.toString());
	}

	/** As construções proibidas de um arquivo (o nome só aparece na mensagem). */
	static List<String> violacoes(String nome, String fonte) {
		var achados = new ArrayList<String>();
		Partes partes = separar(fonte);
		for (Regra r : NO_SQL) {
			if (r.padrao().matcher(partes.literais()).find()) {
				achados.add(nome + ": " + r.nome());
			}
		}
		for (Regra r : NO_CODIGO) {
			if (r.padrao().matcher(partes.codigo()).find()) {
				achados.add(nome + ": " + r.nome());
			}
		}
		boolean falaComOBanco = partes.codigo().contains("JdbcClient") || partes.codigo().contains("jdbc.") || partes.codigo().contains("ResultSet");
		if (falaComOBanco && UM_ZERO.padrao().matcher(partes.codigo()).find()) {
			achados.add(nome + ": " + UM_ZERO.nome());
		}
		return achados;
	}

	// CAF1b.1: o fonte de produção
	@Test
	void caf1b_1_o_sql_de_producao_so_usa_o_que_o_sqlite_e_o_postgres_executam_igual() throws IOException {
		var achados = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(MAIN)) {
			for (Path arquivo : arquivos.filter(p -> p.toString().endsWith(".java")).toList()) {
				String caminho = arquivo.toString().replace(java.io.File.separatorChar, '/');
				if (FORA.stream().anyMatch(caminho::contains)) {
					continue;
				}
				String fonte = Files.readString(arquivo);
				// A classe que traduz o dado genérico é a única que olha Number != 0 de propósito
				if (caminho.endsWith("/BooleanoDoBanco.java")) {
					continue;
				}
				achados.addAll(violacoes(caminho.substring(caminho.indexOf("/assistente/") + 1), fonte));
			}
		}
		assertThat(achados).isEmpty();
	}

	// CAF1b.1: casos de quebra, um arquivo sintético por construção

	@Test
	void caf1b_1_pega_insert_or() {
		assertThat(violacoes("A.java", "class A { String s = \"INSERT OR IGNORE INTO admin (jid) VALUES (?)\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"insert or replace into x\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"INSERT INTO admin (jid) VALUES (?) ON CONFLICT DO NOTHING\"; }")).isEmpty();
	}

	@Test
	void caf1b_1_pega_last_insert_rowid() {
		assertThat(violacoes("A.java", "class A { String s = \"SELECT last_insert_rowid()\"; }")).hasSize(1);
	}

	@Test
	void caf1b_1_pega_total_mas_nao_o_metodo_total_do_java() {
		assertThat(violacoes("A.java", "class A { String s = \"SELECT total(custo_usd) FROM uso\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { long t = prazos.total(); String s = \"SELECT count(*) AS total FROM x\"; }")).isEmpty();
	}

	@Test
	void caf1b_1_pega_is_com_parametro() {
		assertThat(violacoes("A.java", "class A { String s = \"WHERE usuario_id IS ? AND x = ?\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"WHERE id IS NOT ?\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"WHERE id IS NOT DISTINCT FROM ? AND y IS NOT NULL\"; }")).isEmpty();
	}

	@Test
	void caf1b_1_pega_sum_de_comparacao_e_de_coluna_booleana() {
		assertThat(violacoes("A.java", "class A { String s = \"SELECT sum(status = 'conectado') FROM numero\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"SELECT sum(autorizada) FROM conversa\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"SELECT sum(c.ativo) FROM numero c\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"SELECT sum(CASE WHEN status = 'conectado' THEN 1 ELSE 0 END), sum(tokens) FROM numero\"; }"))
				.isEmpty();
	}

	@Test
	void caf1b_1_pega_limit_menos_um() {
		assertThat(violacoes("A.java", "class A { String s = \"SELECT * FROM mensagem ORDER BY id LIMIT -1\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"SELECT * FROM mensagem ORDER BY id LIMIT ?\"; }")).isEmpty();
	}

	@Test
	void caf1b_1_pega_coluna_booleana_igual_a_zero_ou_um() {
		assertThat(violacoes("A.java", "class A { String s = \"WHERE ativo = 1\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"WHERE n.principal = 0\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"UPDATE lembrete SET cancelado = 1 WHERE id = ?\"; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { String s = \"WHERE ativo AND NOT cancelado AND alertas_enviados = 0\"; }")).isEmpty();
		assertThat(violacoes("A.java", "class A { String s = \"SET trocar_senha = TRUE, x = FALSE\"; }")).isEmpty();
	}

	@Test
	void caf1b_1_pega_um_zero_ao_lado_do_jdbc_mas_nao_em_aritmetica_comum() {
		assertThat(violacoes("A.java", "class A { JdbcClient jdbc; Object o = ativo ? 1 : 0; }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { int pos = comSeparador ? 1 : 0; }")).isEmpty();
	}

	@Test
	void caf1b_1_pega_get_int_diferente_de_zero() {
		assertThat(violacoes("A.java", "class A { Object o(ResultSet rs) { return rs.getInt(\"ativo\") != 0; } }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { Object o(ResultSet rs) { return rs.getLong(\"autorizada\") != 0; } }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { Object o(Object v) { return v instanceof Number n && n.longValue() != 0; } }")).hasSize(1);
		assertThat(violacoes("A.java", "class A { Object o(ResultSet rs) { return rs.getBoolean(\"ativo\"); } }")).isEmpty();
	}

	@Test
	void caf1b_1_ignora_comentario_e_o_que_nao_e_sql() {
		assertThat(violacoes("A.java", "/** SELECT total(x), INSERT OR IGNORE, ativo = 1 */ class A { // last_insert_rowid\n int x; }")).isEmpty();
		assertThat(violacoes("A.java", "class A { String url = \"http://x/y\"; // IS ?\n char c = '\"'; String s = \"WHERE ativo\"; }")).isEmpty();
	}
}
