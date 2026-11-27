package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * CAV.9: {@code GET/PUT /api/atendimento/numeros/{n}/retomada}. As recusas da D3 dão 422 com o código e nada é gravado; um texto unicode com emoji é aceito;
 * autenticação e permissão (sem token, expirado, sem a função, só leitura); número que não existe e caminho malformado.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(300)
class RotaDaRetomadaTest extends BaseDaRetomada {

	private static String t(int dias, String texto) {
		return "{\"apos_dias\":" + dias + ",\"texto\":" + new tools.jackson.databind.json.JsonMapper().writeValueAsString(texto) + "}";
	}

	private String url() {
		return ROTA.formatted(numA);
	}

	/** O estado cru da linha de config do número, para provar que uma recusa não gravou nada (inclusive atualizado_em). */
	private String configGravada(long numero) {
		return jdbc.sql("SELECT coalesce((SELECT to_jsonb(r)::text FROM retomada_config r WHERE numero_id = ?), 'sem linha')").param(numero).query(String.class)
				.single();
	}

	private MvcResult gravar(String corpo) {
		return put(url(), tokenDoDono(), corpo);
	}

	private String detalhe(MvcResult r) {
		JsonNode d = json(r).path("detail");
		return d.isString() ? d.asString() : d.toString();
	}

	// ---------------- o que é aceito ----------------

	@Test
	void cav9_1_texto_unicode_com_emoji_e_aceito_e_volta_igual_no_get() {
		jdbc.sql("DELETE FROM retomada_config").update();
		String texto = "Olá! 😀 Ainda podemos ajudar com o seu procedimento? ✨ Qualquer dúvida é só responder 🙏";
		var r = gravar("{\"ligada\":true,\"tentativas\":[" + t(1, texto) + "," + t(3, "日本語 ok") + "]}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("tentativas").get(0).path("texto").asString()).isEqualTo(texto);
		var lido = json(get(url(), tokenDoDono()));
		assertThat(lido.path("ligada").asBoolean()).isTrue();
		assertThat(lido.path("tentativas").get(0).path("texto").asString()).isEqualTo(texto);
		assertThat(lido.path("tentativas").get(1).path("texto").asString()).isEqualTo("日本語 ok");
		assertThat(List.of(lido.propertyNames().toArray())).containsExactlyInAnyOrder("ligada", "tentativas", "janela_inicio", "janela_fim", "dias_da_semana",
				"pausada_por");
		assertThat(lido.path("pausada_por").isNull()).isTrue();
	}

	@Test
	void cav9_2_numero_sem_config_devolve_o_padrao_desligada_09_a_19_seg_a_sab() {
		jdbc.sql("DELETE FROM retomada_config").update();
		var lido = json(get(url(), tokenDoDono()));
		assertThat(lido.path("ligada").asBoolean()).isFalse();
		assertThat(lido.path("tentativas")).isEmpty();
		assertThat(lido.path("janela_inicio").asString()).isEqualTo("09:00");
		assertThat(lido.path("janela_fim").asString()).isEqualTo("19:00");
		assertThat(lido.path("dias_da_semana").toString()).isEqualTo("[\"seg\",\"ter\",\"qua\",\"qui\",\"sex\",\"sab\"]");
	}

	@Test
	void cav9_3_texto_com_500_pontos_de_codigo_de_emoji_passa_e_com_501_nao() {
		assertThat(status(gravar("{\"tentativas\":[" + t(1, "😀".repeat(500)) + "]}"))).isEqualTo(200);
		String antes = configGravada(numA);
		var r = gravar("{\"tentativas\":[" + t(1, "😀".repeat(501)) + "]}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("tentativas_invalidas");
		assertThat(configGravada(numA)).isEqualTo(antes);
	}

	@Test
	void cav9_4_texto_com_espaco_nas_pontas_e_guardado_sem_eles_e_dias_voltam_em_ordem_da_semana() {
		var r = gravar("{\"tentativas\":[" + t(2, "  oi, tudo bem?  \n") + "],\"dias_da_semana\":[\"sab\",\"seg\",\"qua\"]}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("tentativas").get(0).path("texto").asString()).isEqualTo("oi, tudo bem?");
		assertThat(json(r).path("dias_da_semana").toString()).isEqualTo("[\"seg\",\"qua\",\"sab\"]");
	}

	@Test
	void cav9_5_texto_com_sql_e_html_e_guardado_literalmente_sem_efeito() {
		String estranho = "'); DROP TABLE retomada_config; -- <script>alert(1)</script> ${jndi:ldap://x} %s %n";
		assertThat(status(gravar("{\"tentativas\":[" + t(1, estranho) + "]}"))).isEqualTo(200);
		assertThat(json(get(url(), tokenDoDono())).path("tentativas").get(0).path("texto").asString()).isEqualTo(estranho);
		assertThat(contar("retomada_config", "")).isEqualTo(1);
	}

	@Test
	void cav9_6_o_put_parcial_muda_so_o_que_veio_e_o_vazio_nao_muda_nada() {
		assertThat(status(gravar("{}"))).isEqualTo(200);
		var antes = json(get(url(), tokenDoDono()));
		var r = gravar("{\"ligada\":false}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("ligada").asBoolean()).isFalse();
		assertThat(json(r).path("tentativas")).isEqualTo(antes.path("tentativas"));
		assertThat(json(r).path("janela_inicio")).isEqualTo(antes.path("janela_inicio"));
		// desligada pode ficar sem tentativa nenhuma
		assertThat(status(gravar("{\"ligada\":false,\"tentativas\":[]}"))).isEqualTo(200);
	}

	@Test
	void cav9_7_janela_nos_limites_08_00_a_20_00_e_08_00_a_10_00_sao_aceitas() {
		assertThat(status(gravar("{\"janela_inicio\":\"08:00\",\"janela_fim\":\"20:00\"}"))).isEqualTo(200);
		assertThat(status(gravar("{\"janela_inicio\":\"08:00\",\"janela_fim\":\"10:00\"}"))).as("exatamente 2 h").isEqualTo(200);
	}

	@Test
	void cav9_8_o_put_repetido_e_idempotente() {
		String corpo = "{\"ligada\":true,\"tentativas\":[" + t(1, "oi") + "]}";
		var a = json(gravar(corpo));
		var b = json(gravar(corpo));
		assertThat(b).isEqualTo(a);
		assertThat(contar("retomada_config", "")).isEqualTo(1);
	}

	// ---------------- o que é recusado: 422 e nada gravado ----------------

	static Stream<Arguments> recusas() {
		String ok = t(1, "oi, tudo bem?");
		String abertura = "{\"ligada\":true,\"tentativas\":[";
		return Stream.of(
				// link na retomada
				Arguments.of("link_https", abertura + t(1, "Veja em https://exemplo.com/oferta") + "]}", "link_na_retomada"),
				Arguments.of("link_http_maiusculo", abertura + t(1, "HTTP://EXEMPLO.COM") + "]}", "link_na_retomada"),
				Arguments.of("link_www", abertura + t(1, "acesse www.clinica.example") + "]}", "link_na_retomada"),
				Arguments.of("link_dominio_com", abertura + t(1, "agende em minhaclinica.com") + "]}", "link_na_retomada"),
				Arguments.of("link_dominio_com_br", abertura + t(1, "agende em minhaclinica.com.br/agenda") + "]}", "link_na_retomada"),
				Arguments.of("link_wa_me", abertura + t(1, "chama em wa.me/5511999999999") + "]}", "link_na_retomada"),
				Arguments.of("link_bit_ly", abertura + t(1, "oferta em bit.ly/abc123") + "]}", "link_na_retomada"),
				Arguments.of("link_no_segundo_texto", abertura + ok + "," + t(3, "veja https://x.co") + "]}", "link_na_retomada"),
				Arguments.of("link_dominio_fora_da_lista_ee", abertura + t(1, "veja em linktr.ee/clinica") + "]}", "link_na_retomada"),
				Arguments.of("link_dominio_fora_da_lista_clinic", abertura + t(1, "agende em minhaclinica.clinic") + "]}", "link_na_retomada"),
				Arguments.of("link_dominio_fora_da_lista_tech", abertura + t(1, "veja minhaclinica.tech") + "]}", "link_na_retomada"),
				// tentativas
				Arguments.of("quatro_tentativas", abertura + t(1, "a") + "," + t(2, "b") + "," + t(3, "c") + "," + t(4, "d") + "]}", "tentativas_invalidas"),
				Arguments.of("dias_decrescentes", abertura + t(3, "a") + "," + t(1, "b") + "]}", "tentativas_invalidas"),
				Arguments.of("dias_iguais", abertura + t(2, "a") + "," + t(2, "b") + "]}", "tentativas_invalidas"),
				Arguments.of("dia_zero", abertura + t(0, "a") + "]}", "tentativas_invalidas"),
				Arguments.of("dia_negativo", abertura + t(-1, "a") + "]}", "tentativas_invalidas"),
				Arguments.of("dia_31", abertura + t(31, "a") + "]}", "tentativas_invalidas"),
				Arguments.of("dia_enorme", abertura + "{\"apos_dias\":99999999999,\"texto\":\"a\"}]}", "tentativas_invalidas"),
				Arguments.of("dia_fracionado", abertura + "{\"apos_dias\":1.5,\"texto\":\"a\"}]}", "tentativas_invalidas"),
				Arguments.of("dia_texto", abertura + "{\"apos_dias\":\"1\",\"texto\":\"a\"}]}", "tentativas_invalidas"),
				Arguments.of("texto_vazio", abertura + t(1, "") + "]}", "tentativas_invalidas"),
				Arguments.of("texto_so_espacos", abertura + t(1, "   \n  ") + "]}", "tentativas_invalidas"),
				Arguments.of("texto_501", abertura + t(1, "a".repeat(501)) + "]}", "tentativas_invalidas"),
				Arguments.of("texto_numero", abertura + "{\"apos_dias\":1,\"texto\":123}]}", "tentativas_invalidas"),
				Arguments.of("texto_ausente", abertura + "{\"apos_dias\":1}]}", "tentativas_invalidas"),
				Arguments.of("item_nulo", abertura + "null]}", "tentativas_invalidas"),
				Arguments.of("item_lista", abertura + "[1,2]]}", "tentativas_invalidas"),
				Arguments.of("tentativas_objeto", "{\"tentativas\":{\"apos_dias\":1}}", "tentativas_invalidas"),
				Arguments.of("tentativas_texto", "{\"tentativas\":\"oi\"}", "tentativas_invalidas"),
				Arguments.of("tentativas_nulo", "{\"tentativas\":null}", "tentativas_invalidas"),
				Arguments.of("ligada_sem_tentativas", "{\"ligada\":true,\"tentativas\":[]}", "tentativas_invalidas"),
				Arguments.of("texto_com_controle", abertura + t(1, "oi\u0007tchau") + "]}", "tentativas_invalidas"),
				// janela
				Arguments.of("janela_07_a_21", "{\"janela_inicio\":\"07:00\",\"janela_fim\":\"21:00\"}", "janela_invalida"),
				Arguments.of("janela_07_59", "{\"janela_inicio\":\"07:59\",\"janela_fim\":\"12:00\"}", "janela_invalida"),
				Arguments.of("janela_fim_20_01", "{\"janela_inicio\":\"09:00\",\"janela_fim\":\"20:01\"}", "janela_invalida"),
				Arguments.of("janela_menor_que_2h", "{\"janela_inicio\":\"09:00\",\"janela_fim\":\"10:59\"}", "janela_invalida"),
				Arguments.of("janela_invertida", "{\"janela_inicio\":\"18:00\",\"janela_fim\":\"10:00\"}", "janela_invalida"),
				Arguments.of("janela_vazia", "{\"janela_inicio\":\"10:00\",\"janela_fim\":\"10:00\"}", "janela_invalida"),
				Arguments.of("hora_sem_zero", "{\"janela_inicio\":\"9:00\",\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("hora_com_espaco", "{\"janela_inicio\":\"09:00 \",\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("hora_24", "{\"janela_inicio\":\"09:00\",\"janela_fim\":\"24:00\"}", "janela_invalida"),
				Arguments.of("minuto_60", "{\"janela_inicio\":\"09:60\",\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("hora_vazia", "{\"janela_inicio\":\"\",\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("hora_numero", "{\"janela_inicio\":900,\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("hora_nula", "{\"janela_inicio\":null,\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("hora_unicode", "{\"janela_inicio\":\"０９:００\",\"janela_fim\":\"19:00\"}", "janela_invalida"),
				Arguments.of("sem_dias", "{\"dias_da_semana\":[]}", "janela_invalida"),
				Arguments.of("dia_repetido", "{\"dias_da_semana\":[\"seg\",\"seg\"]}", "janela_invalida"),
				Arguments.of("dia_desconhecido", "{\"dias_da_semana\":[\"domingo\"]}", "janela_invalida"),
				Arguments.of("dia_maiusculo", "{\"dias_da_semana\":[\"SEG\"]}", "janela_invalida"),
				Arguments.of("dia_numero", "{\"dias_da_semana\":[1]}", "janela_invalida"),
				Arguments.of("dias_objeto", "{\"dias_da_semana\":{\"seg\":true}}", "janela_invalida"),
				Arguments.of("ligada_texto", "{\"ligada\":\"sim\"}", "corpo_invalido"),
				Arguments.of("ligada_numero", "{\"ligada\":1}", "corpo_invalido"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("recusas")
	void cav9_9_cada_recusa_da_d3_da_422_com_o_codigo_e_nao_grava_nada(String nome, String corpo, String codigo) {
		// uma config conhecida: a recusa não a pode mudar
		assertThat(status(gravar("{\"ligada\":true,\"tentativas\":[" + t(1, "oi, tudo bem?") + "]}"))).isEqualTo(200);
		String antes = configGravada(numA);
		var r = gravar(corpo);
		assertThat(status(r)).as(nome + " -> " + texto(r)).isEqualTo(422);
		assertThat(detalhe(r)).as(nome).isEqualTo(codigo);
		assertThat(configGravada(numA)).as(nome + ": nada gravado").isEqualTo(antes);
	}

	@Test
	void cav9_9_b_texto_com_nul_e_recusado_com_422_e_nada_e_gravado() {
		String antes = configGravada(numA);
		var r = gravar("{\"tentativas\":[" + t(1, "oi\u0000tchau") + "]}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(configGravada(numA)).isEqualTo(antes);
	}

	@Test
	void cav9_10_recusa_num_numero_sem_config_nao_cria_a_linha() {
		jdbc.sql("DELETE FROM retomada_config").update();
		assertThat(status(gravar("{\"ligada\":true,\"tentativas\":[" + t(1, "veja https://x.com") + "]}"))).isEqualTo(422);
		assertThat(contar("retomada_config", "")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"isto não é json", "[]", "\"texto\"", "123", "null", "{\"tentativas\":[", ""})
	void cav9_11_corpo_malformado_ou_de_outro_tipo_nunca_da_5xx_e_nada_e_gravado(String corpo) {
		String antes = configGravada(numA);
		var r = gravar(corpo);
		assertThat(status(r)).as(corpo).isBetween(400, 499);
		assertThat(configGravada(numA)).isEqualTo(antes);
	}

	@Test
	void cav9_12_o_corpo_com_surrogate_solto_em_json_nao_derruba_e_nao_grava() {
		String antes = configGravada(numA);
		var r = gravar("{\"tentativas\":[{\"apos_dias\":1,\"texto\":\"oi \\ud800 tchau\"}]}");
		assertThat(status(r)).isBetween(400, 499);
		assertThat(configGravada(numA)).isEqualTo(antes);
	}

	// ---------------- número e caminho ----------------

	@Test
	void cav9_13_numero_que_nao_existe_404_no_get_e_no_put_e_nada_e_criado() {
		String rota = ROTA.formatted(999_999);
		assertThat(status(get(rota, tokenDoDono()))).isEqualTo(404);
		assertThat(status(put(rota, tokenDoDono(), "{\"ligada\":true,\"tentativas\":[" + t(1, "oi") + "]}"))).isEqualTo(404);
		assertThat(contar("retomada_config", "numero_id = 999999")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "0", "-1", "1.5", "99999999999999999999", "1e3"})
	void cav9_14_numero_id_malformado_da_422(String id) {
		String rota = "/api/atendimento/numeros/" + id + "/retomada";
		assertThat(status(get(rota, tokenDoDono()))).as(id).isEqualTo(422);
		assertThat(status(put(rota, tokenDoDono(), "{}"))).as(id).isEqualTo(422);
	}

	// ---------------- autenticação e permissão ----------------

	@Test
	void cav9_15_sem_token_e_token_expirado_401() {
		assertThat(status(get(url(), null))).isEqualTo(401);
		assertThat(status(put(url(), null, "{}"))).isEqualTo(401);
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(-1))), SEGREDO);
		assertThat(status(get(url(), expirado))).isEqualTo(401);
		assertThat(status(put(url(), expirado, "{}"))).isEqualTo(401);
		assertThat(status(get(url(), "lixo.lixo.lixo"))).isEqualTo(401);
		String outroSegredo = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
				"outro-segredo-sintetico-com-mais-de-32-caracteres!!");
		assertThat(status(get(url(), outroSegredo))).isEqualTo(401);
	}

	@Test
	void cav9_16_usuario_sem_a_funcao_403_so_leitura_le_mas_nao_grava_e_editor_grava() {
		long semFuncao = criarUsuario("sem.funcao", Map.of("atendimento_conversas", "ver"));
		long leitor = criarUsuario("so.leitura", Map.of("atendimento_config", "ver"));
		long editor = criarUsuario("editor", Map.of("atendimento_config", "editar"));
		String corpo = "{\"ligada\":true,\"tentativas\":[" + t(1, "oi") + "]}";
		assertThat(status(get(url(), tokenDoUsuario(semFuncao)))).isEqualTo(403);
		assertThat(status(put(url(), tokenDoUsuario(semFuncao), corpo))).isEqualTo(403);
		assertThat(status(get(url(), tokenDoUsuario(leitor)))).isEqualTo(200);
		String antes = configGravada(numA);
		assertThat(status(put(url(), tokenDoUsuario(leitor), corpo))).isEqualTo(403);
		assertThat(configGravada(numA)).as("o leitor não gravou").isEqualTo(antes);
		assertThat(status(put(url(), tokenDoUsuario(editor), corpo))).isEqualTo(200);
		assertThat(json(get(url(), tokenDoUsuario(editor))).path("ligada").asBoolean()).isTrue();
	}

	@Test
	void cav9_17_usuario_desativado_ou_com_sessao_antiga_401() {
		long u = criarUsuario("antigo", Map.of("atendimento_config", "editar"), 1, 1, 0);
		String token = tokenDoUsuario(u, 1);
		assertThat(status(get(url(), token))).isEqualTo(200);
		jdbc.sql("UPDATE painel_usuario SET versao_sessao = 2 WHERE id = ?").param(u).update();
		assertThat(status(get(url(), token))).as("versão de sessão trocada").isEqualTo(401);
		long inativo = criarUsuario("inativo", Map.of("atendimento_config", "editar"), 1, 0, 0);
		assertThat(status(get(url(), tokenDoUsuario(inativo, 1)))).isEqualTo(401);
	}

	@Test
	void cav9_18_metodos_nao_previstos_nao_viram_escrita() {
		var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url()).header("Authorization", "Bearer " + tokenDoDono())
				.contentType("application/json").content("{}");
		assertThat(status(chamar(b))).isEqualTo(405);
		var d = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url()).header("Authorization", "Bearer " + tokenDoDono());
		assertThat(status(chamar(d))).isEqualTo(405);
	}
}
