package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/** QA do lote 4 (CAX16.7, V53): ataques ao PATCH de anual_no_cartao e à coerência das duas colunas. */
class PlanoAnualNoCartaoQaTest extends BaseDaCobranca {

	private static final String PLANO = "/api/equipe/planos/estetica-essencial";

	private tools.jackson.databind.JsonNode primeiro() {
		return corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0);
	}

	private org.springframework.test.web.servlet.MvcResult anual(String anualJson, String motivoJson) {
		return naEquipe("PATCH", PLANO, "{\"anual_no_cartao\":" + anualJson + motivoJson + "}");
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 24})
	void cax16_7_qa_limites_2_e_24_sao_aceitos(int parcelas) {
		var r = anual("{\"parcelas\":" + parcelas + ",\"parcela_centavos\":1}", ",\"motivo\":\"limite valido\"");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(primeiro().get("anual_no_cartao").get("parcelas").asInt()).isEqualTo(parcelas);
		assertThat(primeiro().get("anual_no_cartao").get("total_centavos").asLong()).isEqualTo(parcelas);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"parcelas\":0,\"parcela_centavos\":100}", "{\"parcelas\":-12,\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":-1}", "{\"parcelas\":12.5,\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":100.5}", "{\"parcelas\":true,\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":\"100\"}", "{\"parcelas\":null,\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":null}", "{\"parcelas\":99999999999999999999,\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":99999999999999999999999}", "{\"parcelas\":2147483648,\"parcela_centavos\":100}",
			"{}", "\"doze\"", "12", "true", "[12,100]", "{\"parcelas\":[12],\"parcela_centavos\":{}}",
			"{\"parcelas\":\"١٢\",\"parcela_centavos\":100}"})
	void cax16_7_qa_anual_malformado_ou_fora_do_limite_da_422_e_nada_grava(String anual) {
		var r = anual(anual, ",\"motivo\":\"ataque de validacao\"");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(primeiro().get("anual_no_cartao").isNull()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", ",\"motivo\":\"\"", ",\"motivo\":\"   \"", ",\"motivo\":null", ",\"motivo\":5"})
	void cax16_7_qa_sem_motivo_valido_da_422_e_nao_grava(String motivo) {
		var r = anual("{\"parcelas\":12,\"parcela_centavos\":23700}", motivo);
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(primeiro().get("anual_no_cartao").isNull()).isTrue();
	}

	@Test
	void cax16_7_qa_nulo_sem_motivo_tambem_da_422_e_nao_apaga() {
		assertThat(status(anual("{\"parcelas\":12,\"parcela_centavos\":23700}", ",\"motivo\":\"cadastrar\""))).isEqualTo(200);
		assertThat(status(anual("null", ""))).isEqualTo(422);
		assertThat(primeiro().get("anual_no_cartao").get("parcelas").asInt()).isEqualTo(12);
	}

	@Test
	void cax16_7_qa_apagar_duas_vezes_e_regravar_e_idempotente() {
		assertThat(status(anual("null", ",\"motivo\":\"apagar sem ter nada\""))).isEqualTo(200);
		assertThat(primeiro().get("anual_no_cartao").isNull()).isTrue();
		for (int i = 0; i < 2; i++) {
			assertThat(status(anual("{\"parcelas\":6,\"parcela_centavos\":50000}", ",\"motivo\":\"regravar\""))).isEqualTo(200);
		}
		assertThat(primeiro().get("anual_no_cartao").get("total_centavos").asLong()).isEqualTo(300000);
		assertThat(status(anual("null", ",\"motivo\":\"apagar\""))).isEqualTo(200);
		assertThat(status(anual("null", ",\"motivo\":\"apagar de novo\""))).isEqualTo(200);
		assertThat(primeiro().get("anual_no_cartao").isNull()).isTrue();
	}

	@Test
	void cax16_7_qa_regravar_troca_as_duas_juntas_e_nao_toca_o_outro_plano() {
		assertThat(status(anual("{\"parcelas\":12,\"parcela_centavos\":23700}", ",\"motivo\":\"primeiro cadastro\""))).isEqualTo(200);
		assertThat(status(anual("{\"parcelas\":10,\"parcela_centavos\":30000}", ",\"motivo\":\"segundo cadastro\""))).isEqualTo(200);
		var a = primeiro().get("anual_no_cartao");
		assertThat(a.get("parcelas").asInt()).isEqualTo(10);
		assertThat(a.get("parcela_centavos").asLong()).isEqualTo(30000);
		assertThat(a.get("total_centavos").asLong()).isEqualTo(300000);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(1).get("anual_no_cartao").isNull()).isTrue();
	}

	@Test
	void cax16_7_qa_plano_inexistente_da_404_e_sem_equipe_da_401_ou_403() {
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/nao-existe",
				"{\"anual_no_cartao\":{\"parcelas\":12,\"parcela_centavos\":100},\"motivo\":\"motivo valido\"}"))).isEqualTo(404);
		var r = enviar("PATCH", PLANO, null, "{\"anual_no_cartao\":{\"parcelas\":12,\"parcela_centavos\":100},\"motivo\":\"motivo valido\"}");
		assertThat(status(r)).isIn(401, 403);
		assertThat(primeiro().get("anual_no_cartao").isNull()).isTrue();
	}

	@Test
	void cax16_7_qa_motivo_com_unicode_e_aceito() {
		assertThat(status(anual("{\"parcelas\":12,\"parcela_centavos\":23700}", ",\"motivo\":\"combinado com a diretoria \\u00e7\\u00e3o \\ud83d\\ude00\"")))
				.isEqualTo(200);
	}

	@Test
	void v53_qa_o_banco_recusa_so_uma_das_duas_colunas_e_valores_fora_do_limite() {
		for (String sql : new String[]{"UPDATE equipe.plano SET anual_parcelas = 12 WHERE codigo = 'estetica-essencial'",
				"UPDATE equipe.plano SET anual_parcela_centavos = 100 WHERE codigo = 'estetica-essencial'",
				"UPDATE equipe.plano SET anual_parcelas = 1, anual_parcela_centavos = 100 WHERE codigo = 'estetica-essencial'",
				"UPDATE equipe.plano SET anual_parcelas = 25, anual_parcela_centavos = 100 WHERE codigo = 'estetica-essencial'",
				"UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 0 WHERE codigo = 'estetica-essencial'",
				"UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = -5 WHERE codigo = 'estetica-essencial'"}) {
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> br.com.confirmia.assistente.base.cliente.ContextoDoCliente
					.naCamadaDaEquipe(() -> jdbc.sql(sql).update())).as(sql).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
		}
	}
}
