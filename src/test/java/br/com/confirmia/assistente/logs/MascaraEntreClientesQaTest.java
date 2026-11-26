package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * QA da F3a (D5, garantia 4): a máscara dos tokens de webhook de todos os clientes sob ataque: número de B removido, instância com metacaracteres de regex e
 * unicode, nome vazio, recarga que falha (a lista anterior vale) e vários clientes.
 */
@Timeout(60)
class MascaraEntreClientesQaTest extends TesteBase {

	private static final Function<String, String> TOKEN = instancia -> "tok-" + instancia + "-abcdef0123456789";

	private MascaraDoRegistro mascara() {
		return new MascaraDoRegistro(Map.of(), TOKEN, relogio.monotonico());
	}

	private static void numeroDe(long cliente, long id, String instancia) {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(cliente, "INSERT INTO cliente (id, nome) VALUES (" + cliente + ", 'C" + cliente + "') ON CONFLICT DO NOTHING");
		banco.semearComoDono(cliente, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + id + ", '" + instancia
				+ "', 'N', false, true, 'conectado', now())");
	}

	@Test
	void caf3_11_qa_instancia_nova_de_um_terceiro_cliente_e_mascarada_na_recarga_e_a_removida_deixa_de_ser() {
		numeroDe(2, 901, "inst-b");
		numeroDe(3, 902, "inst-c");
		var m = mascara();
		m.recarregarTokens(jdbc);
		assertThat(m.mascarar(TOKEN.apply("inst-b") + " " + TOKEN.apply("inst-c"))).isEqualTo("*** ***");
		PostgresDeTeste.compartilhado().semearComoDono(3, "DELETE FROM numero WHERE id = 902");
		relogio.avancar(Duration.ofSeconds(61));
		assertThat(m.mascarar(TOKEN.apply("inst-b") + " " + TOKEN.apply("inst-c"))).as("só o que existe é mascarado").isEqualTo("*** " + TOKEN.apply("inst-c"));
	}

	@Test
	void caf3_11_qa_instancia_com_metacaracteres_de_regex_e_unicode_nao_quebra_a_mascara() {
		numeroDe(2, 903, "a.b(c)[d]+*?$^|\\");
		numeroDe(3, 904, "instância-ção-日本語-😀");
		var m = mascara();
		assertThatCode(() -> m.recarregarTokens(jdbc)).doesNotThrowAnyException();
		String t1 = TOKEN.apply("a.b(c)[d]+*?$^|\\");
		String t2 = TOKEN.apply("instância-ção-日本語-😀");
		assertThat(m.mascarar("x " + t1 + " y " + t2 + " z")).isEqualTo("x *** y *** z");
	}

	@Test
	void caf3_11_qa_recarga_que_falha_mantem_os_tokens_de_todos_os_clientes_ja_conhecidos() {
		numeroDe(2, 905, "inst-b");
		var m = mascara();
		m.recarregarTokens(jdbc);
		var quebrado = JdbcClient.create(new org.springframework.jdbc.datasource.AbstractDataSource() {
			@Override
			public java.sql.Connection getConnection() throws java.sql.SQLException {
				throw new java.sql.SQLException("banco fora");
			}

			@Override
			public java.sql.Connection getConnection(String usuario, String senha) throws java.sql.SQLException {
				return getConnection();
			}
		});
		m.recarregarTokens(quebrado);
		assertThat(m.mascarar("x " + TOKEN.apply("inst-b"))).isEqualTo("x ***");
	}
}
