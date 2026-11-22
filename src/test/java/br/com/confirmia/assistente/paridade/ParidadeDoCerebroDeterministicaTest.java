package br.com.confirmia.assistente.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Spec 18b, D17 (CA18.18): a espera da {@code scripts/paridade/paridade_cerebro.py} passa a ser deterministica. A execucao do script
 * (3 rodadas com {@code TOTAL DIFERENCAS: 0}, mais o caso atrasado de proposito) precisa do Python e dos dois backends no ar e fica na
 * verificacao ponta a ponta; este teste so confere, no texto do script, o que dispensa subir tudo: nao ha mais espera de tempo fixo
 * ({@code time.sleep(minimo)}) por caso, e existe o gancho que atrasa um caso de proposito.
 */
class ParidadeDoCerebroDeterministicaTest {

	private static String script() throws IOException {
		return Files.readString(Path.of("scripts/paridade/paridade_cerebro.py"), StandardCharsets.UTF_8);
	}

	@Test
	void ca18_18_a_espera_por_caso_nao_dorme_um_tempo_minimo_fixo() throws IOException {
		assertThat(script()).as("a espera do caso era time.sleep(minimo): tem de esperar o sendText do caso (por id) na Evolution falsa")
			.doesNotContain("time.sleep(minimo)");
	}

	@Test
	void ca18_18_o_script_tem_o_gancho_que_atrasa_um_caso_de_proposito() throws IOException {
		assertThat(script().toLowerCase()).contains("atras");
	}

	@Test
	void ca18_18_o_script_continua_terminando_com_total_diferencas() throws IOException {
		assertThat(script()).contains("TOTAL DIFERENÇAS");
	}
}
