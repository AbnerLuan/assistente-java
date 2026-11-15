package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.nucleo.TesteBase;

/**
 * CA01.4: parâmetro inválido é 422 com {"detail": ...}, sem eco do valor e sem tocar o banco (a tabela de logs é
 * apagada antes: se a validação a consultasse, o pedido daria 500).
 */
class ValidacaoDeLogsTest extends TesteBase {

	private MvcResult sem422(String nome, String valor) {
		jdbc.sql("DROP TABLE log_servidor").update();
		var r = pegarComoDono(nome, valor);
		assertThat(status(r)).as(nome + "=" + valor).isEqualTo(422);
		assertThat(corpo(r).has("detail")).isTrue();
		if (!valor.isEmpty()) {
			assertThat(texto(r)).doesNotContain(valor);
		}
		assertThat(auditorias()).isEmpty();
		return r;
	}

	@ParameterizedTest
	@ValueSource(strings = { "DEBUG", "CRITICAL", "info", "Error", "", "TODOS", "INFO,ERROR" })
	void ca01_4_nivel_invalido_422_sem_eco(String nivel) {
		sem422("nivel", nivel);
	}

	@Test
	void ca01_4_nivel_enorme_422_sem_eco() {
		sem422("nivel", "x".repeat(500));
	}

	@ParameterizedTest
	@ValueSource(strings = { "%", "a b", "a/b", "a\\b", "x'; DROP TABLE log_servidor;--", "a*", "á", "", "a\n" })
	void ca01_4_origem_fora_do_padrao_422_sem_eco(String origem) {
		sem422("origem", origem);
	}

	@Test
	void ca01_4_origem_acima_de_200_422() {
		sem422("origem", "x".repeat(201));
	}

	@Test
	void ca01_4_origem_de_200_caracteres_e_aceita() {
		assertThat(status(pegarComoDono("origem", "x".repeat(200)))).isEqualTo(200);
		semear(momento(0), "INFO", "o", "m");
		assertThat(jdbc.sql("SELECT count(*) FROM log_servidor").query(Long.class).single()).isEqualTo(1L); // a tabela segue lá
	}

	@Test
	void ca01_4_busca_acima_de_200_caracteres_422_sem_eco() {
		var r = sem422("busca", "Z".repeat(201));
		assertThat(texto(r)).doesNotContain("ZZZZ");
	}

	@Test
	void ca01_4_busca_conta_caracteres_e_nao_unidades_utf16() {
		// 200 emojis são 400 unidades UTF-16, mas 200 caracteres: vale (como o len() do Python)
		assertThat(status(pegarComoDono("busca", "\uD83D\uDE80".repeat(200)))).isEqualTo(200);
		assertThat(status(pegarComoDono("busca", "\uD83D\uDE80".repeat(201)))).isEqualTo(422);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "501", "1000000", "abc", "1.5", "", "٣", "1e2", "0x10" })
	void ca01_4_limite_invalido_422(String limite) {
		sem422("limite", limite);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "abc", "1.5", "99999999999999999999", "", "1e3", "9223372036854775808" })
	void ca01_4_antes_de_invalido_422_sem_eco(String antesDe) {
		sem422("antes_de", antesDe);
	}

	@ParameterizedTest
	@ValueSource(strings = { "9999-12-31", "0001-01-01T00:00:00+14:00", "lixo-ZZZ", "2026-13-45", "2026-10-10T25:00:00",
			"ontem", "2026-10-10T", "<script>x</script>", "2026-02-30", "" })
	void ca01_4_datas_invalidas_ou_extremas_422_sem_eco_no_ate(String valor) {
		sem422("ate", valor);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0001-01-01T00:00:00+14:00", "9999-12-31T23:59:59-14:00", "lixo-ZZZ", "2026-13-45",
			"2026-10-10T25:00:00", "ontem", "2026-10-10T", "<script>x</script>", "" })
	void ca01_4_datas_invalidas_ou_extremas_422_sem_eco_no_desde(String valor) {
		sem422("desde", valor);
	}

	@Test
	void ca01_4_9999_12_31_vale_no_desde_mas_nao_no_ate() {
		assertThat(status(pegarComoDono("desde", "9999-12-31"))).isEqualTo(200);
	}

	@Test
	void ca01_4_desde_ou_ate_com_mais_de_40_caracteres_422() {
		assertThat(status(pegarComoDono("desde", "2026-10-10T10:00:00." + "0".repeat(21)))).isEqualTo(422);
		assertThat(status(pegarComoDono("ate", "2026-10-10T10:00:00." + "0".repeat(21)))).isEqualTo(422);
	}

	@ParameterizedTest
	@ValueSource(strings = { "1", "true", "0", "false", "TRUE", "yes", "no", "on", "off", "t", "f", "y", "n" })
	void ca01_4_auto_aceita_os_booleanos_do_pydantic(String valor) {
		assertThat(status(pegarComoDono("auto", valor))).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = { "talvez", "", "2", "-1", "sim" })
	void ca01_4_auto_invalido_422(String valor) {
		sem422("auto", valor);
	}

	@Test
	void ca01_4_leitura_nao_auditada_quando_a_requisicao_e_invalida() {
		assertThat(status(pegarComoDono("limite", "0"))).isEqualTo(422);
		assertThat(status(pegarComoDono("desde", "lixo"))).isEqualTo(422);
		assertThat(auditorias()).isEmpty();
	}

	@Test
	void ca01_4_422_traz_content_type_json_e_detail() {
		var r = pegarComoDono("limite", "0");
		assertThat(r.getResponse().getContentType()).startsWith("application/json");
		assertThat(corpo(r).get("detail").isString()).isTrue();
	}
}
