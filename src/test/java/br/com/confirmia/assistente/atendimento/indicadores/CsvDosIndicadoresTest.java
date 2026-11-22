package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

/**
 * CA15.13 e CA15.14 (spec 15): GET /api/atendimento/indicadores.csv byte a byte com o Python (D8): BOM, ';', CRLF em toda linha, virgula
 * decimal, escape de formula. Os bytes esperados do cenario vem do oraculo (fixtures csv-cenario*.csv, gerados por indicadores.csv no
 * commit 2615734). Portes de test_spec14_indicadores.py::test_ca14_7_*.
 */
class CsvDosIndicadoresTest extends BaseDosIndicadores {

	private static final String CABECALHO = String.join(";", CsvDosIndicadores.COLUNAS);

	private static String semBom(byte[] bytes) {
		String t = new String(bytes, StandardCharsets.UTF_8);
		return t.startsWith("\uFEFF") ? t.substring(1) : t;
	}

	// port: test_spec14_indicadores.py::test_ca14_7_bom_separador_linhas_e_sem_telefone
	@Test
	void ca15_13_formato_cabecalhos_bom_separador_crlf_e_sem_telefone() {
		montarCenario();
		jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(A_TEL, numA).update();
		var r = csv("2026-10-12", "2026-10-14");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.cabecalho("Content-Disposition")).isEqualTo("attachment; filename=\"indicadores-2026-10-12-a-2026-10-14.csv\"");
		// D8: o Python manda "text/csv; charset=utf-8"; o Tomcat pode reescrever sem o espaco (divergencia aceita e registrada)
		assertThat(r.cabecalho("Content-Type").replace(" ", "").toLowerCase()).isEqualTo("text/csv;charset=utf-8");
		byte[] b = r.bytes();
		assertThat(b[0] & 0xff).isEqualTo(0xEF);
		assertThat(b[1] & 0xff).isEqualTo(0xBB);
		assertThat(b[2] & 0xff).isEqualTo(0xBF);
		String texto = semBom(b);
		assertThat(texto).endsWith("\r\n");
		var linhas = List.of(texto.split("\r\n", -1));
		assertThat(linhas.getLast()).isEmpty();
		linhas = linhas.subList(0, linhas.size() - 1);
		assertThat(linhas.getFirst()).isEqualTo(CABECALHO);
		assertThat(linhas.size() - 1).isEqualTo(3 * apelidosDosNumeros().size());
		for (String l : linhas) {
			assertThat(l.split(";", -1)).hasSize(15);
		}
		for (String proibido : List.of(A_TEL, B_TEL, "@s.whatsapp.net", "5542999990001", "5511999990000")) {
			assertThat(texto).doesNotContain(proibido);
		}
		var l12 = linhas.stream().filter(l -> l.startsWith("2026-10-12;João - Vendas")).toList();
		assertThat(l12).hasSize(1);
		var c = l12.getFirst().split(";", -1);
		assertThat(List.of(c).subList(2, 11)).containsExactly("1", "1", "3", "2", "2", "0", "0", "0", "0");
		assertThat(c[11]).isEqualTo("40,0");
	}

	@Test
	void ca15_13_corpo_inteiro_byte_a_byte_igual_ao_do_python_no_cenario() {
		montarCenario();
		var doPython = new HashMap<String, String>();
		for (String l : recurso("csv-cenario.csv").substring(1).split("\r\n")) {
			String[] c = l.split(";", 3);
			doPython.put(c[0] + ";" + c[1], l + "\r\n");
		}
		var esperado = new StringBuilder("\uFEFF").append(CABECALHO).append("\r\n");
		for (String dia : List.of("2026-10-12", "2026-10-13", "2026-10-14")) {
			for (String apelido : apelidosDosNumeros()) {
				String linha = doPython.get(dia + ";" + apelido);
				// numeros que o oraculo nao tem (a base da 14 pode ter outros) saem zerados, como o Calculo do Python faz para celula vazia
				esperado.append(linha != null ? linha : dia + ";" + apelido + ";0;0;0;0;0;0;0;0;0;;;;\r\n");
			}
		}
		var r = csv("2026-10-12", "2026-10-14");
		assertThat(r.bytes()).isEqualTo(esperado.toString().getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void ca15_13_filtro_por_numero_so_traz_as_linhas_dele_byte_a_byte() {
		montarCenario();
		var r = csv("2026-10-12", "2026-10-14", "numero_id", String.valueOf(numA));
		assertThat(new String(r.bytes(), StandardCharsets.UTF_8)).isEqualTo(recurso("csv-cenario-a.csv"));
		assertThat(r.cabecalho("Content-Disposition")).contains("indicadores-2026-10-12-a-2026-10-14.csv");
	}

	// port: test_spec14_indicadores.py::test_ca14_4_sem_resposta_e_csv_filtram_o_numero (a parte do CSV)
	@Test
	void ca15_13_filtro_por_numero_nao_traz_o_outro() {
		long c = conv(numB, J1);
		msg(c, "user", "2026-10-12T09:00:00");
		String texto = csvTexto("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA));
		var linhas = List.of(texto.strip().split("\r\n"));
		assertThat(linhas).hasSize(2);
		assertThat(texto).doesNotContain("Maria - Suporte");
		assertThat(linhas.get(1).split(";")[1]).isEqualTo("João - Vendas");
	}

	// port: test_spec14_indicadores.py::test_ca14_7_escape_de_formula_e_separador
	static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> apelidos() {
		return java.util.stream.Stream.of(
				org.junit.jupiter.params.provider.Arguments.of("=HYPERLINK(\"http://x\")", "\"'=HYPERLINK(\"\"http://x\"\")\""),
				org.junit.jupiter.params.provider.Arguments.of("+5511", "'+5511"), org.junit.jupiter.params.provider.Arguments.of("-1+1", "'-1+1"),
				org.junit.jupiter.params.provider.Arguments.of("@SUM(A1)", "'@SUM(A1)"),
				org.junit.jupiter.params.provider.Arguments.of("Vendas; Sul", "\"Vendas; Sul\""),
				org.junit.jupiter.params.provider.Arguments.of("Diz \"oi\"", "\"Diz \"\"oi\"\"\""),
				org.junit.jupiter.params.provider.Arguments.of("normal", "normal"));
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.MethodSource("apelidos")
	void ca15_13_escape_de_formula_separador_e_aspas_no_apelido(String apelido, String esperado) {
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params(apelido, numA).update();
		String texto = csvTexto("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA));
		String linha = texto.split("\r\n")[1];
		assertThat(linha).startsWith("2026-10-12;" + esperado + ";");
	}

	@Test
	void ca15_13_tab_no_inicio_ganha_apostrofo_sem_aspas() {
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params("\tTab", numA).update();
		String texto = csvTexto("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA));
		assertThat(texto.split("\r\n")[1]).startsWith("2026-10-12;'\tTab;");
	}

	@Test
	void ca15_13_apelido_com_quebra_de_linha_vai_entre_aspas_e_cr_ganha_apostrofo() {
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params("l1\nl2", numA).update();
		String texto = csvTexto("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA));
		assertThat(texto).contains("2026-10-12;\"l1\nl2\";0;");
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params("\rR", numA).update();
		assertThat(csvTexto("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA))).contains("2026-10-12;\"'\rR\";0;");
	}

	// port: test_spec14_indicadores.py::test_ca14_7_tempo_grande_no_csv_de_ponta_a_ponta
	@Test
	void ca15_13_14_dias_de_espera_saem_como_1209600_virgula_0_sem_notacao_cientifica() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-09-01T10:00:00");
		msg(c, "atendente", "2026-09-15T10:00:00");
		String texto = csvTexto("2026-09-01", "2026-09-01", "numero_id", String.valueOf(numA));
		var campos = texto.split("\r\n")[1].split(";", -1);
		assertThat(campos[11]).isEqualTo("1209600,0");
		assertThat(texto).doesNotContain("e+");
	}

	@Test
	void ca15_13_emoji_e_rtl_no_apelido_saem_em_utf8() {
		String apelido = "Vendas \u05e9\u05dc\u05d5\u05dd \uD83D\uDE00 ç";
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params(apelido, numA).update();
		var r = csv("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA));
		assertThat(r.bytes()).containsSequence(apelido.getBytes(StandardCharsets.UTF_8));
	}

	// port: test_spec14_indicadores.py::test_leituras_simultaneas... (o formato nao muda com o volume): 90 dias
	@Test
	void ca15_13_periodo_de_90_dias_traz_uma_linha_por_dia_e_numero_com_crlf_em_toda_linha() {
		var r = csv("2026-07-19", "2026-10-16");
		assertThat(r.status()).isEqualTo(200);
		String texto = semBom(r.bytes());
		assertThat(texto.split("\r\n", -1)).hasSize(1 + 90 * apelidosDosNumeros().size() + 1);
		assertThat(texto.replace("\r\n", "")).doesNotContain("\n").doesNotContain("\r");
	}

	// CA15.14: periodo vazio
	@Test
	void ca15_14_banco_so_com_os_numeros_da_cabecalho_e_uma_linha_por_dia_e_numero_com_0_e_vazio() {
		String texto = csvTexto("2026-10-12", "2026-10-14");
		var linhas = new ArrayList<>(List.of(texto.split("\r\n", -1)));
		assertThat(linhas.removeLast()).isEmpty();
		assertThat(linhas.removeFirst()).isEqualTo(CABECALHO);
		assertThat(linhas).hasSize(3 * apelidosDosNumeros().size());
		for (String l : linhas) {
			assertThat(l).endsWith(";0;0;0;0;0;0;0;0;0;;;;");
		}
		assertThat(texto).endsWith(";0;0;0;0;0;0;0;0;0;;;;\r\n");
	}
}
