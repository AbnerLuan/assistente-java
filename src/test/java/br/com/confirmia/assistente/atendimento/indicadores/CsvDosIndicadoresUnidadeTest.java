package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * CA15.13 / D8 (spec 15), unitario: CsvDosIndicadores.celula byte a byte com o celula_csv do Python. Cada valor esperado foi gerado no
 * oraculo (celula_csv no .venv do repo Python, commit 2615734). Sem Spring.
 */
class CsvDosIndicadoresUnidadeTest {

	// port: test_spec14_indicadores.py::test_ca14_7_celula_numerica_com_virgula
	@Test
	void ca15_13_real_inteiro_e_nulo() {
		assertThat(CsvDosIndicadores.celula(102.5)).isEqualTo("102,5");
		assertThat(CsvDosIndicadores.celula(null)).isEqualTo("");
		assertThat(CsvDosIndicadores.celula(7)).isEqualTo("7");
		assertThat(CsvDosIndicadores.celula(7L)).isEqualTo("7");
		assertThat(CsvDosIndicadores.celula(0)).isEqualTo("0");
		assertThat(CsvDosIndicadores.celula(-3)).isEqualTo("-3");
	}

	// port: test_spec14_indicadores.py::test_ca14_7_tempo_grande_sem_notacao_cientifica
	@Test
	void ca15_13_real_grande_nunca_em_notacao_cientifica() {
		assertThat(CsvDosIndicadores.celula(1209600.0)).isEqualTo("1209600,0");
		assertThat(CsvDosIndicadores.celula(1e16)).isEqualTo("10000000000000000,0");
		assertThat(CsvDosIndicadores.celula(1e22)).isEqualTo("10000000000000000000000,0");
	}

	@Test
	void ca15_13_real_uma_casa_pelo_valor_binario_exato_meio_par() {
		assertThat(CsvDosIndicadores.celula(0.0)).isEqualTo("0,0");
		assertThat(CsvDosIndicadores.celula(0.05)).isEqualTo("0,1");
		assertThat(CsvDosIndicadores.celula(0.15)).isEqualTo("0,1");
		assertThat(CsvDosIndicadores.celula(0.25)).isEqualTo("0,2");
		assertThat(CsvDosIndicadores.celula(0.35)).isEqualTo("0,3");
		assertThat(CsvDosIndicadores.celula(0.04)).isEqualTo("0,0");
		assertThat(CsvDosIndicadores.celula(0.95)).isEqualTo("0,9");
		assertThat(CsvDosIndicadores.celula(2.675)).isEqualTo("2,7");
		assertThat(CsvDosIndicadores.celula(-1.5)).isEqualTo("-1,5");
		assertThat(CsvDosIndicadores.celula(123456789.25)).isEqualTo("123456789,2");
		assertThat(CsvDosIndicadores.celula(-0.0)).isEqualTo("-0,0");
	}

	// port: test_spec14_indicadores.py::test_ca14_7_escape_de_formula_e_separador
	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
			`=1+1`|`'=1+1`
			`+5`|`'+5`
			`-x`|`'-x`
			`@a`|`'@a`
			`-`|`'-`
			`a;b`|`"a;b"`
			`q"q`|`"q""q"`
			`normal`|`normal`
			` =x`|` =x`
			`'=x`|`'=x`
			`ç😀`|`ç😀`
			""")
	void ca15_13_texto_escape_de_formula_e_aspas(String entrada, String esperado) {
		assertThat(CsvDosIndicadores.celula(entrada)).isEqualTo(esperado);
	}

	@Test
	void ca15_13_apostrofo_vem_antes_das_aspas_e_cr_lf_forcam_aspas() {
		assertThat(CsvDosIndicadores.celula("=HYPERLINK(\"http://x\")")).isEqualTo("\"'=HYPERLINK(\"\"http://x\"\")\"");
		assertThat(CsvDosIndicadores.celula("=a;b")).isEqualTo("\"'=a;b\"");
		assertThat(CsvDosIndicadores.celula("\tTab")).isEqualTo("'\tTab");
		assertThat(CsvDosIndicadores.celula("\rR")).isEqualTo("\"'\rR\"");
		assertThat(CsvDosIndicadores.celula("l1\nl2")).isEqualTo("\"l1\nl2\"");
		assertThat(CsvDosIndicadores.celula("\r\n")).isEqualTo("\"'\r\n\"");
		assertThat(CsvDosIndicadores.celula("")).isEqualTo("");
	}

	@Test
	void ca15_13_colunas_sao_as_15_do_python_na_ordem() {
		assertThat(CsvDosIndicadores.COLUNAS).isEqualTo(List.of("dia", "numero", "conversas_atendidas", "contatos_novos",
				"mensagens_recebidas", "rodadas", "respondidas_ia", "respondidas_colaborador", "sem_resposta", "fora_do_horario",
				"transferencias", "primeira_resposta_mediana_s", "primeira_resposta_p90_s", "espera_transferencia_mediana_s",
				"espera_transferencia_p90_s"));
	}
}
