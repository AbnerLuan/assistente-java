package br.com.confirmia.assistente.conversas;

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
 * CA06.18 (D14): o que as specs 02 e 04 fixaram vale para as rotas novas com corpo: teto de 1 MiB (413), UTF-8 inválido
 * antes do token (400), o corpo antes do token (422 {@code json_invalid}, sem 401 nem 403), o 422 no formato do pydantic
 * (só {@code loc}, {@code msg}, {@code type}) e {@code {id}} fora de 1..2^63-1 (422) nas rotas com id. Sete rotas: POST e PUT
 * de conversa, destino, fatos, perfil, resumo e o POST de admins.
 */
class HerdadosDeConversasTest extends BaseDeConversas {

	private static final int TETO = 1_048_576;
	private static final String MSG_BYTES = "Input should be a valid dictionary or object to extract fields from";

	private long alvo;
	private long agente;

	@BeforeEach
	void semear() {
		agente = destino().id();
		alvo = novaConversa(JID_A);
	}

	record Alvo(String nome, String metodo, String url, String valido, String invalido, List<Erro> erros) {

		@Override
		public String toString() {
			return nome;
		}
	}

	static Stream<Arguments> rotasComCorpo() {
		return Stream.of(
				Arguments.of(new Alvo("POST conversas", "POST", "/api/conversas",
						"{\"jid\": \"5511900000099\", \"destino_tipo\": \"AGENTE\", \"destino_id\": {ag}}", "{}",
						List.of(erro("missing", "Field required", "body", "jid"),
								erro("missing", "Field required", "body", "destino_tipo")))),
				Arguments.of(new Alvo("PUT conversa", "PUT", "/api/conversas/{c}", "{\"apelido\": \"X\"}",
						"{\"autorizada\": null}", List.of(erro("bool_type", "Input should be a valid boolean", "body", "autorizada")))),
				Arguments.of(new Alvo("PUT destino", "PUT", "/api/conversas/{c}/destino",
						"{\"tipo\": \"AGENTE\", \"id\": {ag}}", "{}", List.of(erro("missing", "Field required", "body", "tipo")))),
				Arguments.of(new Alvo("POST fatos", "POST", "/api/conversas/{c}/fatos", "{\"texto\": \"novo\"}", "{}",
						List.of(erro("missing", "Field required", "body", "texto")))),
				Arguments.of(new Alvo("PUT perfil", "PUT", "/api/conversas/{c}/perfil", "{\"conteudo_md\": \"p\"}", "{}",
						List.of(erro("missing", "Field required", "body", "conteudo_md")))),
				Arguments.of(new Alvo("PUT resumo", "PUT", "/api/conversas/{c}/resumo", "{\"resumo\": \"r\"}", "{}",
						List.of(erro("missing", "Field required", "body", "resumo")))),
				Arguments.of(new Alvo("POST admins", "POST", "/api/admins", "{\"jid\": \"5521977771111\"}", "{}",
						List.of(erro("missing", "Field required", "body", "jid")))));
	}

	static Stream<Arguments> rotasComIdDeConversa() {
		return rotasComCorpo().filter(a -> ((Alvo) a.get()[0]).url().contains("{c}"));
	}

	private String url(Alvo a) {
		return a.url().replace("{c}", "" + alvo);
	}

	private String json(Alvo a, String modelo) {
		return modelo.replace("{ag}", "" + agente);
	}

	private MvcResult enviarBytes(Alvo a, String token, byte[] corpo, String tipo) {
		return enviar(a.metodo(), url(a), token, corpo, tipo, null);
	}

	private MvcResult enviarJson(Alvo a, String token, String json) {
		return enviarBytes(a, token, json(a, json).getBytes(StandardCharsets.UTF_8), "application/json");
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
		return contarConversas() + "/" + contar("SELECT count(*) FROM fato") + "/" + contar("SELECT count(*) FROM admin") + "/"
				+ contar("SELECT count(*) FROM perfil") + "/" + conversaNoBanco(alvo);
	}

	private String soVer() {
		return usuario("so-ver", Map.of("conversas", "ver", "admins_whatsapp", "ver"));
	}

	// --- teto de 1 MiB ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_acima_de_1_mib_da_413_antes_do_json_do_token_e_da_permissao_e_sem_auditoria(Alvo a) {
		String antes = estado();
		byte[] grande = preenchido(json(a, a.valido()), TETO + 1);
		espera413(enviarBytes(a, null, grande, "application/json"));
		espera413(enviarBytes(a, "lixo", grande, "application/json"));
		espera413(enviarBytes(a, tokenDoDono(), grande, "application/json"));
		espera413(enviarBytes(a, soVer(), grande, "application/json"));
		espera413(enviarBytes(a, tokenDoDono(), preenchido("{", TETO + 1), "application/json"));
		assertThat(estado()).isEqualTo(antes);
		assertThat(auditoriaTodas()).as("o 413 vem antes da auditoria").isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_exatamente_1_mib_ainda_passa(Alvo a) {
		var r = enviarBytes(a, tokenDoDono(), preenchido(json(a, a.valido()), TETO), "application/json");
		assertThat(status(r)).as(texto(r)).isNotEqualTo(413).isLessThan(300);
	}

	// --- UTF-8 inválido ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_utf8_invalido_da_400_antes_do_token(Alvo a) {
		var out = new ByteArrayOutputStream();
		out.writeBytes("{\"jid\": \"a".getBytes(StandardCharsets.UTF_8));
		out.write(0xFF);
		out.writeBytes("b\", \"texto\": \"x\", \"resumo\": \"x\", \"conteudo_md\": \"x\", \"tipo\": \"AGENTE\"}".getBytes(StandardCharsets.UTF_8));
		byte[] bytes = out.toByteArray();
		String antes = estado();
		for (String token : new String[] { null, "lixo", tokenDoDono() }) {
			var r = enviarBytes(a, token, bytes, "application/json");
			assertThat(status(r)).as("token=" + token).isEqualTo(400);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"There was an error parsing the body\"}");
		}
		assertThat(estado()).isEqualTo(antes);
	}

	// --- o 422 no formato do pydantic ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_campo_invalido_da_o_422_do_pydantic_so_com_loc_msg_type(Alvo a) {
		String antes = estado();
		var r = enviarJson(a, tokenDoDono(), a.invalido());
		assertThat(erros(r)).containsExactlyElementsOf(a.erros());
		assertThat(estado()).isEqualTo(antes);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_json_invalido_da_422_json_invalid_com_a_posicao(Alvo a) {
		espera422(enviarJson(a, tokenDoDono(), "{"), "json_invalid", "JSON decode error", "body", 1);
		espera422(enviarJson(a, tokenDoDono(), "{\"texto\": }"), "json_invalid", "JSON decode error", "body", 10);
		espera422(enviarJson(a, tokenDoDono(), "nao é json"), "json_invalid", "JSON decode error", "body", 0);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_json_invalido_sem_token_ou_com_token_ruim_da_422_nao_401_e_nao_grava_auditoria(Alvo a) {
		for (String token : new String[] { null, "lixo" }) {
			espera422(enviarJson(a, token, "{"), "json_invalid", "JSON decode error", "body", 1);
		}
		assertThat(auditoriaTodas()).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_json_invalido_com_usuario_so_ver_da_422_nao_403_e_audita_422(Alvo a) {
		var r = enviarJson(a, soVer(), "{");
		espera422(r, "json_invalid", "JSON decode error", "body", 1);
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst().get("status")).isEqualTo(422L);
		assertThat(l.getFirst().get("metodo")).isEqualTo(a.metodo());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_json_valido_com_campo_invalido_e_so_ver_da_403_nao_422(Alvo a) {
		var r = enviarJson(a, soVer(), a.invalido());
		assertThat(status(r)).isEqualTo(403);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_corpo_que_nao_e_objeto_json_da_422_model_attributes_type_ou_missing(Alvo a) {
		espera422(enviarJson(a, tokenDoDono(), "[1]"), "model_attributes_type", MSG_BYTES, "body");
		espera422(enviarJson(a, tokenDoDono(), "1"), "model_attributes_type", MSG_BYTES, "body");
		espera422(enviarJson(a, tokenDoDono(), "\"x\""), "model_attributes_type", MSG_BYTES, "body");
		espera422(enviarJson(a, tokenDoDono(), "null"), "missing", "Field required", "body");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_json_valido_com_text_plain_ou_sem_content_type_da_422_model_attributes_type_para_o_dono(Alvo a) {
		String antes = estado();
		byte[] bytes = json(a, a.valido()).getBytes(StandardCharsets.UTF_8);
		espera422(enviarBytes(a, tokenDoDono(), bytes, "text/plain"), "model_attributes_type", MSG_BYTES, "body");
		espera422(enviarBytes(a, tokenDoDono(), bytes, null), "model_attributes_type", MSG_BYTES, "body");
		assertThat(estado()).isEqualTo(antes);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_sem_token_e_corpo_valido_da_401_e_nada_muda(Alvo a) {
		String antes = estado();
		espera(enviarJson(a, null, a.valido()), 401, AUSENTE);
		assertThat(estado()).isEqualTo(antes);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComCorpo")
	void ca06_18_o_corpo_valido_do_dono_passa_e_audita(Alvo a) {
		var r = enviarJson(a, tokenDoDono(), a.valido());
		assertThat(status(r)).as(texto(r)).isBetween(200, 201);
		assertThat(auditoriaTodas()).hasSize(1);
	}

	// --- {id} fora da faixa e corpo e caminho juntos ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComIdDeConversa")
	void ca06_18_id_fora_de_1_a_2_63_menos_1_da_422_e_o_maximo_da_404(Alvo a) {
		String modelo = a.url();
		for (String ruim : new String[] { "0", "-1", "9223372036854775808" }) {
			var r = enviar(a.metodo(), modelo.replace("{c}", ruim), tokenDoDono(), json(a, a.valido()).getBytes(StandardCharsets.UTF_8),
					"application/json", null);
			assertThat(status(r)).as(a + " " + ruim + ": " + texto(r)).isEqualTo(422);
		}
		var r = enviar(a.metodo(), modelo.replace("{c}", "" + MAIOR_ID), tokenDoDono(),
				json(a, a.valido()).getBytes(StandardCharsets.UTF_8), "application/json", null);
		espera(r, 404, NAO_ENCONTRADA);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComIdDeConversa")
	void ca06_18_caminho_e_corpo_ruins_ficam_na_mesma_lista_caminho_primeiro(Alvo a) {
		var r = enviar(a.metodo(), a.url().replace("{c}", "0"), tokenDoDono(), json(a, a.invalido()).getBytes(StandardCharsets.UTF_8),
				"application/json", null);
		var lista = erros(r);
		assertThat(lista.getFirst()).isEqualTo(erro("greater_than_equal", MAIOR_QUE_UM, "path", "id"));
		assertThat(lista.subList(1, lista.size())).containsExactlyElementsOf(a.erros());
	}
}
