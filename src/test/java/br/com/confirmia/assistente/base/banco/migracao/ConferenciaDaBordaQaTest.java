package br.com.confirmia.assistente.base.banco.migracao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F1c: a API devolve data como o texto de hoje pela borda (uuuu-MM-dd'T'HH:mm:ss, fora log_servidor/central_lembrete). Se a origem
 * guarda o texto de outro jeito (espaço no lugar do T, sem segundos, fração, deslocamento, Z), a aplicação passa a mostrar OUTRO texto depois
 * da troca. A conferência de contagem e hash compara instantes, então fecha OK e a diferença passa em silêncio. Aqui ela tem de acusar
 * DIVERGE (o migrador recusa; a CLI sai com 1), em coluna timestamptz comum.
 */
class ConferenciaDaBordaQaTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

	@ParameterizedTest(name = "origem \"{0}\"")
	@ValueSource(strings = {"2026-10-01 10:00:00", "2026-10-01 10:00", "2026-10-01T10:00", "2026-10-01T10:00:00.123456", "2026-10-01T10:00:00.5",
			"2026-10-01T10:00:00+00:00", "2026-10-01T10:00:00-03:00", "2026-10-01T10:00:00Z"})
	void qa_f1c_texto_de_data_que_a_borda_nao_devolveria_igual_faz_a_conferencia_divergir(String texto) throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (1, 'i', 'a', ?)", texto);
			var banco = PostgresDeTeste.migradoNaV3();
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("numero").hasMessageContaining("DIVERGE");
		}
	}

	@Test
	void qa_f1c_cli_sai_com_1_quando_a_data_da_origem_nao_sobrevive_a_borda() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (1, 'i', 'a', '2026-10-01 10:00')");
			var banco = PostgresDeTeste.migradoNaV3();
			var saida = new ByteArrayOutputStream();
			var erro = new ByteArrayOutputStream();
			int codigo = MigradorCli.executar(new String[]{"--sqlite", origem.arquivo().toString(), "--url", banco.url(), "--usuario", PostgresDeTeste.DONO,
					"--fuso", "America/Sao_Paulo"}, banco.senhaDoDono(), new PrintStream(saida, true, StandardCharsets.UTF_8),
					new PrintStream(erro, true, StandardCharsets.UTF_8));
			String texto = saida.toString(StandardCharsets.UTF_8) + erro.toString(StandardCharsets.UTF_8);
			assertThat(codigo).as(texto).isEqualTo(1);
			assertThat(texto).contains("DIVERGE");
		}
	}

	@Test
	void qa_f1c_texto_ja_no_formato_da_borda_continua_conferindo_ok() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (1, 'i', 'a', '2026-10-01T10:00:00')");
			// as duas colunas que a borda devolve em outro formato (log com .SSS, lembrete com deslocamento) seguem a regra delas
			origem.sql("INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem) VALUES (1, '2026-10-01T10:00:00.123', 'INFO', 'o', 'm')");
			var banco = PostgresDeTeste.migradoNaV3();
			assertThat(MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP).ok()).isTrue();
		}
	}

	/** O gravador sempre escreve .SSS, e 11 linhas da produção terminam em .000: elas migram sem DIVERGE e a API devolve o mesmo texto. */
	@Test
	void qa_f1c_log_com_milissegundo_zero_migra_sem_divergir_e_volta_com_000() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem) VALUES (1, '2026-10-01T10:00:00.000', 'INFO', 'o', 'm')");
			origem.sql("INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem) VALUES (2, '2026-10-01T10:00:01.250', 'INFO', 'o', 'm')");
			var banco = PostgresDeTeste.migradoNaV3();
			assertThat(MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP).ok()).isTrue();
			assertThat(br.com.confirmia.assistente.base.banco.AdaptadorDaBorda.textoDaData("log_servidor", "criado_em",
					java.time.Instant.parse("2026-10-01T13:00:00Z"), SP)).isEqualTo("2026-10-01T10:00:00.000");
		}
	}

	/** Sem .SSS no log o migrador recusa: a API passaria a mostrar o .000. */
	@Test
	void qa_f1c_log_sem_fracao_na_origem_diverge() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem) VALUES (1, '2026-10-01T10:00:00', 'INFO', 'o', 'm')");
			var banco = PostgresDeTeste.migradoNaV3();
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("log_servidor").hasMessageContaining("DIVERGE");
		}
	}
}
