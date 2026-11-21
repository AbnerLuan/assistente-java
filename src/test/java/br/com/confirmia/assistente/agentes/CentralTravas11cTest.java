package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * Spec 11c, CA11c.1 (travas: D2, D18, D19) e CA11c.20 (licoes de teste, D17), lendo os scripts e as fontes como texto: nenhum processo sobe,
 * nenhuma rede. O {@code paridade_central.py --parte c} so roda nas portas 19150-19199 (Central falsa 19151, Anthropic 19152, Evolution 19153,
 * transcritor 19154, Python 19160 e Java 19170), recusa a hora entre 23:50 e 00:10 de Sao Paulo, exige a raiz do Python da extracao (D2) com o SHA
 * do central.py e do OpenAPI, nao le {@code .env} e imprime {@code TOTAL DIFERENCAS}. Tambem: nenhuma espera girando em laco nos testes da 11c, e
 * relogio com offset (nunca {@code LocalDateTime}).
 */
class CentralTravas11cTest {

	private static String le(String caminho) throws IOException {
		return Files.readString(Path.of(caminho), StandardCharsets.UTF_8);
	}

	@Test
	void ca11c_1_o_script_de_paridade_parte_c_declara_as_portas_a_faixa_e_o_texto_do_total() throws Exception {
		String fonte = le("scripts/paridade/paridade_central.py");
		assertThat(fonte).contains("--parte").contains("\"c\"").contains("19150").contains("19199").contains("19151").contains("19152").contains("19153")
			.contains("19154").contains("19160").contains("19170").contains("TOTAL DIFERENÇAS");
		assertThat(fonte).contains("BASE_DAS_PORTAS + 49");
		assertThat(fonte).contains("C:\\Temp\\par11c");
		assertThat(fonte).doesNotContain("load_dotenv").doesNotContain("dotenv");
	}

	@Test
	void ca11c_1_o_script_recusa_porta_fora_da_faixa_raiz_ausente_sha_diferente_e_a_hora_de_virada() throws Exception {
		String fonte = le("scripts/paridade/paridade_central.py");
		assertThat(fonte).contains("CENTRAL_URL").contains("ANTHROPIC_BASE_URL").contains("EVOLUTION_URL").contains("TRANSCRITOR_URL");
		assertThat(fonte).contains("--raiz-python").contains("ASSISTENTE_PY_RAIZ");
		assertThat(fonte).contains("9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924");
		assertThat(fonte).contains("456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f");
		assertThat(fonte).contains("23:50").contains("00:10");
		assertThat(fonte).contains("CENTRAL_NUMERO").contains("MEU_NUMERO").contains("5500000000001").contains("tok-sintetico-paridade-central-0001");
		assertThat(fonte).contains("memoria.db");
	}

	static Stream<String> scriptsQueLeemOPython() {
		return Stream.of("scripts/paridade/exportar_ferramentas_central.py", "scripts/paridade/subir_python.py", "scripts/paridade/subir_python_cerebro.py",
				"scripts/paridade/subir_python_painel.py", "scripts/paridade/subir_python_passe.py", "scripts/paridade/paridade_central.py",
				"src/test/resources/python/gerar_fixtures_central.py", "src/test/resources/python/gerar_fixtures_pendencias.py");
	}

	// D2: nenhum script do Java le o working tree do repo Python: a raiz vem de --raiz-python ou ASSISTENTE_PY_RAIZ, e sem uma das duas ele recusa
	@ParameterizedTest
	@MethodSource("scriptsQueLeemOPython")
	void ca11c_1_os_scripts_que_leem_o_python_exigem_a_raiz_da_extracao(String script) throws Exception {
		String fonte = le(script);
		assertThat(fonte).as(script).contains("ASSISTENTE_PY_RAIZ").contains("--raiz-python");
	}

	@Test
	void ca11c_1_o_readme_e_o_claude_md_citam_o_caminho_novo_e_a_extracao() throws Exception {
		for (String doc : List.of("scripts/paridade/README.md", "CLAUDE.md")) {
			String texto = le(doc);
			assertThat(texto).as(doc).contains("C:\\Git\\pessoal\\assistente-py").contains("2615734");
			assertThat(texto).as(doc).doesNotContain("C:\\Git\\Assistente");
		}
		assertThat(le("scripts/paridade/README.md")).contains("--parte c").contains("19150");
	}

	@Test
	void ca11c_1_a_central_falsa_do_script_aceita_a_faixa_de_19000_a_19199() throws Exception {
		String fonte = le("scripts/paridade/central_falsa.py");
		assertThat(fonte).contains("19000").contains("19199");
	}

	@Test
	void ca11c_1_o_token_e_os_numeros_do_teste_sao_sinteticos() {
		assertThat(CentralFalsa.TOKEN).isEqualTo("tok-sintetico-central-0001");
		assertThat(BaseDaCentral.DONO).startsWith("55000000000");
		assertThat(BaseDaCentral.OUTRO).startsWith("55000000000");
		assertThat(BaseDaCentral.GRUPO_CENTRAL).isEqualTo("120363000000000077@g.us");
	}

	// --- CA11c.20 ---

	static Stream<Path> fontesDaOnze() throws IOException {
		try (Stream<Path> todos = Files.walk(Path.of("src/test/java"))) {
			return todos.filter(p -> {
				String n = p.getFileName().toString();
				return n.matches("Central(Contas|Edicoes|Investimentos)(Qa)?Test\\.java") || n.equals("CentralContrato11cTest.java") || n.equals("BaseDaCentral11c.java")
						|| n.equals("CentralOraculo11cTest.java") || n.equals("CentralWebhook11cTest.java") || n.equals("CentralOferta11cTest.java")
						|| n.equals("GravacaoComMetodoTest.java") || n.equals("TurnoHojeTest.java") || n.equals("ValidadoresDaCentralTest.java")
						|| n.equals("ResultadoDeEscritaTest.java");
			}).toList().stream();
		}
	}

	@ParameterizedTest
	@MethodSource("fontesDaOnze")
	void ca11c_20_nenhum_teste_da_11c_espera_girando_em_laco(Path fonte) throws IOException {
		String texto = Files.readString(fonte, StandardCharsets.UTF_8);
		assertThat(texto).as(fonte.toString()).doesNotContain("onSpinWait");
		assertThat(Pattern.compile("while\\s*\\([^)]*\\)\\s*\\{[^}]*(sleep|yield)", Pattern.DOTALL).matcher(texto).find()).as("while com sleep em " + fonte).isFalse();
		assertThat(Pattern.compile("while\\s*\\([^)]*\\)\\s*\\{\\s*\\}").matcher(texto).find()).as("while vazio em " + fonte).isFalse();
	}

	@ParameterizedTest
	@MethodSource("fontesDaOnze")
	void ca11c_20_os_testes_da_11c_montam_o_relogio_com_offset_e_nunca_com_localdatetime(Path fonte) throws IOException {
		String texto = Files.readString(fonte, StandardCharsets.UTF_8);
		assertThat(texto).as(fonte.toString()).doesNotContain("LocalDateTime.of(").doesNotContain("relogio.definir(LocalDateTime");
		assertThat(texto).as(fonte.toString()).doesNotContain("Instant.now()");
	}
}
