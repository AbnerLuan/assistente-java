package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.TesteDeIntegracao;

/**
 * CA10.7 (D7, db.py:54-76): a função SQLite {@code sem_acento}, registrada em toda conexão do pool: NFKD, sem os caracteres de
 * classe combinatória diferente de 0 e casefold completo (ß vira ss, ﬁ vira fi); valor que não é texto devolve NULL.
 */
class SemAcentoTest extends TesteDeIntegracao {

	@Autowired
	private JdbcClient jdbc;

	private String semAcento(String texto) {
		return jdbc.sql("SELECT sem_acento(?)").param(texto).query(String.class).single();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "São Paulo|sao paulo", "SÃO PAULO|sao paulo", "Straße|strasse", "STRAẞE|strasse", "ﬁnal|final",
			"ＡＢＣ|abc", "Ⅻ|xii", "ç ñ ü|c n u", "İstanbul|istanbul", "ΣΑΣ|σασ", "σας|σασ", "ǅ|dz", "ﬃ|ffi", "Ω|ω", "①|1", "½|1⁄2" })
	void ca10_7_nfkd_sem_combinantes_e_casefold(String entrada, String esperado) {
		assertThat(semAcento(entrada)).isEqualTo(esperado);
	}

	@Test
	void ca10_7_nfd_e_composto_dao_o_mesmo_resultado() {
		assertThat(semAcento("São")).isEqualTo("sao");
		assertThat(semAcento("São")).isEqualTo("sao");
	}

	@Test
	void ca10_7_hebraico_e_arabe_perdem_so_os_sinais_combinantes() {
		assertThat(semAcento("שָׁלוֹם")).isEqualTo("שלום");
		assertThat(semAcento("مَرْحَبًا")).isEqualTo("مرحبا");
	}

	@Test
	void ca10_7_japones_emoji_e_ascii_passam_sem_mudar_alem_do_nfkd() {
		assertThat(semAcento("日本語のテキスト")).isEqualTo("日本語のテキスト");
		assertThat(semAcento("🎉 festa")).isEqualTo("🎉 festa");
		assertThat(semAcento("abc 123 %_\\'")).isEqualTo("abc 123 %_\\'");
		assertThat(semAcento("")).isEqualTo("");
	}

	@Test
	void ca10_7_fullwidth_percent_vira_percent_ascii() {
		assertThat(semAcento("％")).isEqualTo("%");
	}

	@Test
	void ca10_7_valor_que_nao_e_texto_devolve_null() {
		assertThat(jdbc.sql("SELECT sem_acento(123)").query((rs, i) -> rs.getString(1)).list()).containsExactly((String) null);
		assertThat(jdbc.sql("SELECT sem_acento(1.5)").query((rs, i) -> rs.getString(1)).list()).containsExactly((String) null);
		assertThat(jdbc.sql("SELECT sem_acento(NULL)").query((rs, i) -> rs.getString(1)).list()).containsExactly((String) null);
		assertThat(jdbc.sql("SELECT sem_acento(x'41')").query((rs, i) -> rs.getString(1)).list()).containsExactly((String) null);
	}

	@Test
	void ca10_7_texto_com_nul_e_grande_nao_quebra() {
		assertThat(semAcento("abc\u0000zzz")).isEqualTo("abc\u0000zzz");
		assertThat(semAcento("Á".repeat(100_000))).isEqualTo("a".repeat(100_000));
	}

	@Test
	void ca10_7_a_funcao_vale_em_toda_conexao_do_pool_dentro_de_transacao_e_no_like() {
		jdbc.sql("CREATE TEMP TABLE t_sem_acento (x TEXT)").update();
		jdbc.sql("INSERT INTO t_sem_acento VALUES ('Fui a São Paulo'), ('nada')").update();
		var achados = jdbc.sql("SELECT x FROM t_sem_acento WHERE sem_acento(x) LIKE ? ESCAPE '\\'").param("%sao paulo%")
			.query(String.class).list();
		assertThat(achados).containsExactly("Fui a São Paulo");
	}
}
