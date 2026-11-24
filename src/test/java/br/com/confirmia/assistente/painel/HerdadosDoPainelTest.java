package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA05.14 (D10): o que as specs 02 e 04 já fixaram vale para as rotas novas com corpo (POST e PUT de agentes e de
 * serviços e o POST {@code /api/servicos/testar}): teto de 1 MiB (413), UTF-8 inválido antes do token (400), o corpo antes
 * do token (422 {@code json_invalid}, sem 401 nem 403), o 422 no formato do pydantic e {@code {id}} fora de 1..2^63-1
 * (422) nas rotas com id.
 */
class HerdadosDoPainelTest extends BaseDePainel {

	private static final int TETO = 1_048_576;
	private static final String MSG_BYTES = "Input should be a valid dictionary or object to extract fields from";

	private long agente;
	private long servico;

	@BeforeEach
	void semear() {
		agente = agente("Alvo");
		servico = servico("Alvo", "http://10.0.0.5/hook", "{}", 1, 0);
	}

	record Alvo(String nome, String metodo, String url, String validoJson, List<Erro> faltando) {

		@Override
		public String toString() {
			return nome;
		}
	}

	static Stream<Arguments> rotasComCorpo() {
		var agenteFalta = List.of(erro("missing", "Field required", "body", "nome"),
				erro("missing", "Field required", "body", "system_prompt"));
		var servicoFalta = List.of(erro("missing", "Field required", "body", "nome"),
				erro("missing", "Field required", "body", "webhook_url"));
		var testarFalta = List.of(erro("missing", "Field required", "body", "webhook_url"));
		return Stream.of(
				Arguments.of(new Alvo("POST agentes", "POST", "/api/agentes", "{\"nome\": \"Novo\", \"system_prompt\": \"p\"}",
						agenteFalta)),
				Arguments.of(new Alvo("PUT agentes", "PUT", "/api/agentes/{a}", "{\"nome\": \"Alvo\", \"system_prompt\": \"p\"}",
						agenteFalta)),
				Arguments.of(new Alvo("POST servicos", "POST", "/api/servicos",
						"{\"nome\": \"Novo\", \"webhook_url\": \"http://10.0.0.5/x\"}", servicoFalta)),
				Arguments.of(new Alvo("PUT servicos", "PUT", "/api/servicos/{s}",
						"{\"nome\": \"Alvo\", \"webhook_url\": \"http://10.0.0.5/hook\"}", servicoFalta)),
				Arguments.of(new Alvo("POST testar", "POST", "/api/servicos/testar", "{\"webhook_url\": \"http://127.0.0.1:1/x\"}",
						testarFalta)));
	}

	private String url(Alvo a) {
		return a.url().replace("{a}", "" + agente).replace("{s}", "" + servico);
	}

	private MvcResult enviarBytes(Alvo a, String token, byte[] corpo, String tipo) {
		return enviar(a.metodo(), url(a), token, corpo, tipo, null);
	}

	private MvcResult enviarJson(Alvo a, String token, String json) {
		return enviarBytes(a, token, json.getBytes(StandardCharsets.UTF_8), "application/json");
	}

	private static byte[] preenchido(String prefixo, int bytes) {
		var out = new ByteArrayOutputStream();
		out.writeBytes(prefixo.getBytes(StandardCharsets.UTF_8));
		while (out.size() < bytes) {
			out.write(' ');
		}
		return out.toByteArray();
	}

	private void espera413(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(413);
		assertThat(texto(r).replaceAll("\\s*([:{}])\\s*", "$1")).isEqualTo("{\"detail\":\"Corpo grande demais\"}");
	}

	private String estado() {
		return contarAgentes() + "/" + contarServicos() + "/" + linhaDoAgente(agente) + "/" + linhaDoServico(servico);
	}

	// --- teto de 1 MiB ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_acima_de_1_mib_da_413_antes_do_json_do_token_e_da_permissao_e_sem_auditoria(Alvo a) {
		String antes = estado();
		byte[] grande = preenchido(a.validoJson(), TETO + 1);
		espera413(enviarBytes(a, null, grande, "application/json"));
		espera413(enviarBytes(a, "lixo", grande, "application/json"));
		espera413(enviarBytes(a, tokenDoDono(), grande, "application/json"));
		espera413(enviarBytes(a, usuario("so-ver", Map.of("agentes", "ver", "servicos", "ver")), grande, "application/json"));
		espera413(enviarBytes(a, tokenDoDono(), preenchido("{", TETO + 1), "application/json"));
		assertThat(estado()).isEqualTo(antes);
		assertThat(auditoriaTodas()).as("o 413 vem antes da auditoria").isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_exatamente_1_mib_ainda_passa(Alvo a) {
		var r = enviarBytes(a, tokenDoDono(), preenchido(a.validoJson(), TETO), "application/json");
		assertThat(status(r)).as(texto(r)).isNotEqualTo(413).isLessThan(300);
	}

	// --- UTF-8 inválido ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_utf8_invalido_da_400_so_com_token_valido_e_401_sem_ele(Alvo a) {
		var out = new ByteArrayOutputStream();
		out.writeBytes("{\"nome\": \"a".getBytes(StandardCharsets.UTF_8));
		out.write(0xFF);
		out.writeBytes("b\", \"system_prompt\": \"p\", \"webhook_url\": \"http://x\"}".getBytes(StandardCharsets.UTF_8));
		byte[] bytes = out.toByteArray();
		for (String token : new String[]{null, "lixo", tokenDoDono()}) {
			var r = enviarBytes(a, token, bytes, "application/json");
			if (token != null && token.equals("lixo") || token == null) {
				// FI-1, regra 4: o token vem antes do corpo
				assertThat(status(r)).as("token=" + token).isEqualTo(401);
				continue;
			}
			assertThat(status(r)).as("token=" + token).isEqualTo(400);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"There was an error parsing the body\"}");
		}
		assertThat(contarAgentes()).isEqualTo(1);
		assertThat(contarServicos()).isEqualTo(1);
	}

	// --- o 422 no formato do pydantic ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_campos_faltando_dao_o_422_do_pydantic_so_com_loc_msg_type(Alvo a) {
		var r = enviarJson(a, tokenDoDono(), "{}");
		assertThat(erros(r)).containsExactlyElementsOf(a.faltando());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_json_invalido_da_422_json_invalid_com_a_posicao(Alvo a) {
		espera422(enviarJson(a, tokenDoDono(), "{"), "json_invalid", "JSON decode error", "body");
		espera422(enviarJson(a, tokenDoDono(), "{\"nome\": }"), "json_invalid", "JSON decode error", "body");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_json_invalido_sem_token_ou_com_token_ruim_da_401_antes_do_corpo_e_nao_grava_auditoria(Alvo a) {
		// FI-1, regra 4: token antes do corpo
		espera(enviarJson(a, null, "{"), 401, AUSENTE);
		espera(enviarJson(a, "lixo", "{"), 401, INVALIDO);
		assertThat(auditoriaTodas()).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_json_invalido_com_usuario_so_ver_da_403_antes_do_corpo_e_audita_403(Alvo a) {
		var r = enviarJson(a, usuario("so-ver", Map.of("agentes", "ver", "servicos", "ver")), "{");
		// FI-1, regra 4: permissão antes do corpo
		assertThat(status(r)).as(texto(r)).isEqualTo(403);
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst().get("status")).isEqualTo(403L);
		assertThat(l.getFirst().get("metodo")).isEqualTo(a.metodo());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_json_valido_com_campo_invalido_e_so_ver_da_403_nao_422(Alvo a) {
		var r = enviarJson(a, usuario("so-ver", Map.of("agentes", "ver", "servicos", "ver")), "{}");
		assertThat(status(r)).isEqualTo(403);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_json_valido_com_text_plain_ou_sem_content_type_da_422_model_attributes_type_para_o_dono(Alvo a) {
		espera422(enviarBytes(a, tokenDoDono(), a.validoJson().getBytes(StandardCharsets.UTF_8), "text/plain"),
				"model_attributes_type", MSG_BYTES, "body");
		espera422(enviarBytes(a, tokenDoDono(), a.validoJson().getBytes(StandardCharsets.UTF_8), null), "model_attributes_type",
				MSG_BYTES, "body");
		assertThat(contarAgentes()).isEqualTo(1);
		assertThat(contarServicos()).isEqualTo(1);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca05_14_sem_token_e_corpo_valido_da_401_e_nada_muda(Alvo a) {
		String antes = estado();
		espera(enviarJson(a, null, a.validoJson()), 401, AUSENTE);
		assertThat(estado()).isEqualTo(antes);
	}

	// --- {id} fora da faixa ---

	record RotaComId(String nome, String metodo, String modelo, String corpo) {

		@Override
		public String toString() {
			return nome;
		}
	}

	static Stream<Arguments> rotasComId() {
		return Stream.of(
				Arguments.of(new RotaComId("GET agente", "GET", "/api/agentes/{id}", null)),
				Arguments.of(new RotaComId("PUT agente", "PUT", "/api/agentes/{id}",
						"{\"nome\": \"Alvo\", \"system_prompt\": \"p\"}")),
				Arguments.of(new RotaComId("DELETE agente", "DELETE", "/api/agentes/{id}", null)),
				Arguments.of(new RotaComId("duplicar", "POST", "/api/agentes/{id}/duplicar", null)),
				Arguments.of(new RotaComId("conversas do agente", "GET", "/api/agentes/{id}/conversas", null)),
				Arguments.of(new RotaComId("GET servico", "GET", "/api/servicos/{id}", null)),
				Arguments.of(new RotaComId("PUT servico", "PUT", "/api/servicos/{id}",
						"{\"nome\": \"Alvo\", \"webhook_url\": \"http://10.0.0.5/hook\"}")),
				Arguments.of(new RotaComId("DELETE servico", "DELETE", "/api/servicos/{id}", null)),
				Arguments.of(new RotaComId("testar com id", "POST", "/api/servicos/{id}/testar", null)));
	}

	private MvcResult chamarId(RotaComId r, String id) {
		return enviar(r.metodo(), r.modelo().replace("{id}", id), tokenDoDono(),
				r.corpo() == null ? null : r.corpo().getBytes(StandardCharsets.UTF_8), r.corpo() == null ? null : "application/json",
				null);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComId")
	void ca05_14_id_fora_de_1_a_2_elevado_a_63_menos_1_da_422_e_nada_muda(RotaComId rota) {
		String antes = contarAgentes() + "/" + contarServicos();
		espera422(chamarId(rota, "0"), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		espera422(chamarId(rota, "-1"), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		espera422(chamarId(rota, "9223372036854775808"), "less_than_equal", MENOR_QUE_MAX, "path", "id");
		espera422(chamarId(rota, "99999999999999999999999"), "less_than_equal", MENOR_QUE_MAX, "path", "id");
		espera422(chamarId(rota, "abc"), "int_parsing", INT_PARSING, "path", "id");
		assertThat(contarAgentes() + "/" + contarServicos()).isEqualTo(antes);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComId")
	void ca05_14_o_maior_id_valido_e_404_e_nao_estoura(RotaComId rota) {
		var r = chamarId(rota, "" + MAIOR_ID);
		assertThat(status(r)).as(texto(r)).isEqualTo(404);
		// controle: a mesma rota com um id que existe responde 2xx (senão o 404 seria só "rota ausente")
		long existente = rota.modelo().startsWith("/api/agentes") ? agente : servico;
		var ok = chamarId(rota, "" + existente);
		assertThat(status(ok)).as(rota + ": " + texto(ok)).isBetween(200, 299);
	}
}
