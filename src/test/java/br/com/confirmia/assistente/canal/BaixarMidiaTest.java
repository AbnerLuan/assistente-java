package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/** CA08.8: baixarMidia devolve os bytes do base64; falha da Evolution lança (quem chama trata). Fonte: canal.py:269-280. */
@Timeout(90)
class BaixarMidiaTest extends BaseComEvolution {

	private byte[] baixar(String id) throws Exception {
		return canal(idPrincipal).baixarMidia(chaveDaMensagem(id));
	}

	@Test
	void ca08_8_devolve_os_bytes_do_base64_e_faz_o_post_certo() throws Exception {
		evo.midia("audio!".getBytes(StandardCharsets.UTF_8));
		assertThat(baixar("M1")).isEqualTo("audio!".getBytes(StandardCharsets.UTF_8));
		var p = evo.chamadas("midia").getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/chat/getBase64FromMediaMessage/" + principal());
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(p.json().propertyNames()).containsExactlyInAnyOrder("message", "convertToMp4");
		assertThat(p.json().get("convertToMp4").isBoolean()).isTrue();
		assertThat(p.json().get("convertToMp4").asBoolean()).isFalse();
		assertThat(p.json().get("message").get("key").get("id").asString()).isEqualTo("M1");
		assertThat(p.json().get("message").get("key").get("remoteJid").asString()).isEqualTo(CLIENTE);
	}

	@Test
	void ca08_8_bytes_binarios_quaisquer_voltam_identicos() throws Exception {
		byte[] todos = new byte[256];
		for (int i = 0; i < 256; i++) {
			todos[i] = (byte) i;
		}
		evo.midia(todos);
		assertThat(baixar("M1")).isEqualTo(todos);
	}

	@Test
	void ca08_8_cinco_mib_mais_um_byte_voltam_inteiros() throws Exception {
		byte[] grande = new byte[5 * 1024 * 1024 + 1];
		java.util.Arrays.fill(grande, (byte) 'x');
		evo.midia(grande);
		assertThat(baixar("M1")).hasSize(5 * 1024 * 1024 + 1);
	}

	// base64.b64decode sem validate: ignora o que está fora do alfabeto (quebra de linha, espaço, asterisco)
	@ParameterizedTest
	@ValueSource(strings = { "YXVk\\naW8h", "YXVk aW8h", "YXV*kaW8h", "YX\\r\\nVkaW8h\\n", "  YXVkaW8h  " })
	void ca08_8_base64_com_caracteres_estranhos_no_meio_e_decodificado_como_o_b64decode(String corpo) throws Exception {
		evo.corpoDaMidia("{\"base64\":\"" + corpo + "\"}");
		assertThat(baixar("M1")).isEqualTo("audio!".getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void ca08_8_base64_vazio_devolve_bytes_vazios() throws Exception {
		evo.corpoDaMidia("{\"base64\":\"\"}");
		assertThat(baixar("M1")).isEmpty();
		assertThat(evo.chamadas("midia")).as("a Evolution foi consultada").hasSize(1);
	}

	@Test
	void ca08_8_status_500_lanca() {
		evo.falhar("midia", "500");
		assertThatThrownBy(() -> baixar("M1")).isInstanceOf(Exception.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "404", "403", "nao_json", "vazio", "derrubar" })
	void ca08_8_falhas_http_corpo_que_nao_e_json_e_queda_lancam(String modo) {
		evo.falhar("midia", modo);
		assertThatThrownBy(() -> baixar("M1")).isInstanceOf(Exception.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"base64\":null}", "{\"base64\":123}", "[\"x\"]", "{\"outro\":\"YXVkaW8h\"}", "{\"base64\":[\"YXVk\"]}" })
	void ca08_8_corpo_sem_base64_utilizavel_lanca(String corpo) {
		evo.corpoDaMidia(corpo);
		assertThatThrownBy(() -> baixar("M1")).isInstanceOf(Exception.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "YXVkaW8", "YXVka", "YXVkaW8hY" })
	void ca08_8_preenchimento_errado_lanca(String base64) {
		evo.corpoDaMidia("{\"base64\":\"" + base64 + "\"}");
		assertThatThrownBy(() -> baixar("M1")).isInstanceOf(Exception.class);
	}

	// CA08.8: timeout de leitura de 30 s (TIMEOUT_MIDIA). Leva ~30 s de relógio real.
	@Test
	void ca08_8_timeout_de_leitura_em_30_segundos_lanca() {
		evo.atrasar("midia", 35_000);
		long inicio = System.nanoTime();
		assertThatThrownBy(() -> baixar("M1")).isInstanceOf(Exception.class);
		assertThat((System.nanoTime() - inicio) / 1e9).isBetween(29.0, 34.0);
	}
}
