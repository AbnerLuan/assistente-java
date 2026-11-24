package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * CA03.7, unitário: whatsapp.jid_valido/limpar_nome e canal.identidade/telefone_do_jid/lid_do_jid do Python, e o
 * resolver_jid/resolver_autor de roteamento.py:262-285. Os valores esperados foram obtidos executando as funções
 * puras do Python.
 */
class JidsTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String PESSOA = "5500000000001@s.whatsapp.net";
	private static final String OUTRA = "5500000000002@s.whatsapp.net";
	private static final String GRUPO = "120363000000000001@g.us";

	private static JsonNode no(String json) {
		return JSON.readTree(json);
	}

	// --- jid_valido ---

	@ParameterizedTest
	@ValueSource(strings = {PESSOA, "0@s.whatsapp.net", GRUPO, "5500000000001-1600000000@g.us", "1-2@g.us"})
	void ca03_7_jid_valido_aceita(String jid) {
		assertThat(Jids.valido(jid)).isTrue();
		// port: test_jid_valido_aceita
	}

	static Stream<String> jidsInvalidos() {
		return Stream.of("", " ", "5500000000001@S.WHATSAPP.NET", "5500000000001@s.whatsapp.NET", "5500000000001@G.US",
				"120363000000000001@G.us", " 5500000000001@s.whatsapp.net", "5500000000001@s.whatsapp.net ",
				"5500000000001@s.whatsapp.net\n", "5500000000001@s.whatsapp.net\r\n", "\n5500000000001@s.whatsapp.net",
				"120363000000000001@g.us\n", "5500000000001@s.whatsapp.net\u0000",
				"٥٥١١٩@s.whatsapp.net", "５５１１@s.whatsapp.net",
				"١٢٣-٤٥٦@g.us", "123-٤٥٦@g.us", "¹²³@s.whatsapp.net",
				"5500000000001@sXwhatsappXnet", "123@gXus", "5500000000001-1@s.whatsapp.net", "1-2-3@g.us", "123@lid",
				"status@broadcast", "123@newsletter", "123@broadcast", "5500000000001:12@s.whatsapp.net", "-@g.us",
				"---@g.us", "-123@g.us", "123-@g.us", "123--456@g.us", "@s.whatsapp.net", "@g.us", "@lid", "s.whatsapp.net",
				"g.us", "5500 00000001@s.whatsapp.net", "5500000000001@@s.whatsapp.net",
				"5500000000001@s.whatsapp.net@s.whatsapp.net", "+5500000000001", "5500000000001",
				"5500000000001@s.whatsapp.net​", "‮5500000000001@s.whatsapp.net", "abc@s.whatsapp.net",
				"x@@g.us", "9".repeat(10_000) + "@s.whatsapp.net\n");
	}

	@ParameterizedTest
	@MethodSource("jidsInvalidos")
	void ca03_7_jid_valido_recusa(String jid) {
		assertThat(Jids.valido(jid)).as(jid.length() > 80 ? "jid enorme" : jid).isFalse();
		// port: test_jid_valido_recusa, test_jid_malformado_422, test_grupo_sem_digitos_ou_hifen_malposto_422
	}

	@Test
	void ca03_7_jid_valido_recusa_nulo() {
		assertThat(Jids.valido(null)).isFalse();
	}

	@Test
	void ca03_7_jid_valido_aceita_jid_enorme_so_de_digitos() {
		assertThat(Jids.valido("9".repeat(10_000) + "@s.whatsapp.net")).isTrue();
	}

	// --- resolver_jid ---

	static Stream<Arguments> chavesDeJid() {
		return Stream.of(
				Arguments.of("{\"remoteJid\":\"" + PESSOA + "\"}", PESSOA),
				Arguments.of("{\"remoteJid\":\"" + GRUPO + "\"}", GRUPO),
				Arguments.of("{\"remoteJid\":\"5500000000001-1600000000@g.us\"}", "5500000000001-1600000000@g.us"),
				// @lid usa remoteJidAlt
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\",\"remoteJidAlt\":\"" + OUTRA + "\"}", OUTRA),
				// só @lid consulta remoteJidAlt: um alt forjado não redireciona
				Arguments.of("{\"remoteJid\":\"" + PESSOA + "\",\"remoteJidAlt\":\"" + OUTRA + "\"}", PESSOA),
				// o que não dá para endereçar vira ""
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\"}", ""),
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\",\"remoteJidAlt\":null}", ""),
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\",\"remoteJidAlt\":\"\"}", ""),
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\",\"remoteJidAlt\":123}", ""),
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\",\"remoteJidAlt\":[\"" + OUTRA + "\"]}", ""),
				Arguments.of("{\"remoteJid\":\"100000000000001@lid\",\"remoteJidAlt\":{\"jid\":\"" + OUTRA + "\"}}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\"@s.whatsapp.net\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\"123@lid\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\"5500000000002@S.WHATSAPP.NET\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\"5500000000002@s.whatsapp.net\\n\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\" 5500000000002@s.whatsapp.net\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\"status@broadcast\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@lid\",\"remoteJidAlt\":\"123@newsletter\"}", ""),
				Arguments.of("{\"remoteJid\":\"@lid\"}", ""),
				Arguments.of("{\"remoteJid\":\"@s.whatsapp.net\"}", ""),
				Arguments.of("{\"remoteJid\":\"@g.us\"}", ""),
				Arguments.of("{\"remoteJid\":\"s.whatsapp.net\"}", ""),
				Arguments.of("{\"remoteJid\":\"g.us\"}", ""),
				Arguments.of("{\"remoteJid\":\"status@broadcast\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@newsletter\"}", ""),
				Arguments.of("{\"remoteJid\":\"5500000000001@S.WHATSAPP.NET\"}", ""),
				Arguments.of("{\"remoteJid\":\"5500000000001@s.whatsapp.net\\n\"}", ""),
				Arguments.of("{\"remoteJid\":\"123@LID\"}", ""),
				Arguments.of("{\"remoteJid\":null,\"remoteJidAlt\":\"" + PESSOA + "\"}", ""),
				Arguments.of("{\"remoteJid\":5,\"remoteJidAlt\":\"" + PESSOA + "\"}", ""),
				Arguments.of("{\"remoteJid\":[\"x\"]}", ""),
				Arguments.of("{\"remoteJid\":5511}", ""),
				Arguments.of("{\"remoteJid\":true}", ""),
				Arguments.of("{\"remoteJid\":{\"a\":1}}", ""),
				Arguments.of("{\"remoteJid\":\"\"}", ""),
				Arguments.of("{}", ""));
	}

	@ParameterizedTest
	@MethodSource("chavesDeJid")
	void ca03_7_resolver_jid(String key, String esperado) {
		assertThat(Jids.resolverJid(no(key))).as(key).isEqualTo(esperado);
		// port: test_webhook_jid_vazio_nao_cria_pendente, test_lid_com_alt_invalido_ignorado,
		// test_remote_jid_quase_valido_nao_vira_pendente, test_remote_jid_valido_ignora_alt, test_resolver_jid_nunca_devolve_invalido
	}

	// --- resolver_autor ---

	static Stream<Arguments> chavesDeAutor() {
		return Stream.of(
				// individual: o autor é o próprio jid, qualquer que seja o participant
				Arguments.of("{}", PESSOA, PESSOA),
				Arguments.of("{\"participant\":\"" + OUTRA + "\"}", PESSOA, PESSOA),
				// grupo
				Arguments.of("{\"participant\":\"" + OUTRA + "\"}", GRUPO, OUTRA),
				Arguments.of("{\"participant\":\"999@lid\",\"participantAlt\":\"" + OUTRA + "\"}", GRUPO, OUTRA),
				Arguments.of("{\"participant\":\"999@lid\",\"participantAlt\":\"5500000000002@S.WHATSAPP.NET\"}", GRUPO, ""),
				Arguments.of("{\"participant\":\"999@lid\",\"participantAlt\":null}", GRUPO, ""),
				Arguments.of("{\"participant\":\"999@lid\",\"participantAlt\":5500000000002}", GRUPO, ""),
				Arguments.of("{\"participant\":\"999@lid\"}", GRUPO, ""),
				Arguments.of("{\"participant\":[\"x\"]}", GRUPO, ""),
				Arguments.of("{\"participant\":{\"jid\":\"" + OUTRA + "\"}}", GRUPO, ""),
				Arguments.of("{\"participant\":5500000000002}", GRUPO, ""),
				Arguments.of("{\"participant\":null}", GRUPO, ""),
				Arguments.of("{\"participant\":\"\"}", GRUPO, ""),
				Arguments.of("{}", GRUPO, ""),
				// válido como jid, mas não é pessoa: não serve de autor
				Arguments.of("{\"participant\":\"" + GRUPO + "\"}", GRUPO, ""),
				Arguments.of("{\"participant\":\"5500000000002@s.whatsapp.net\\n\"}", GRUPO, ""),
				Arguments.of("{\"participant\":\"5500000000002:3@s.whatsapp.net\"}", GRUPO, ""),
				Arguments.of("{\"participant\":\"status@broadcast\"}", GRUPO, ""));
	}

	@ParameterizedTest
	@MethodSource("chavesDeAutor")
	void ca03_7_resolver_autor(String key, String jid, String esperado) {
		assertThat(Jids.resolverAutor(no(key), jid)).as(key + " em " + jid).isEqualTo(esperado);
		// port: test_participant_tipos_estranhos, test_participant_invalido_nao_e_gravado_como_autor
	}

	// --- canal.identidade / telefone_do_jid / lid_do_jid ---

	static Stream<Arguments> identidades() {
		// jid, identidade, telefone, lid (valores do Python)
		return Stream.of(
				Arguments.of(PESSOA, PESSOA, "5500000000001", null),
				Arguments.of("5500000000001:4@s.whatsapp.net", PESSOA, "5500000000001", null),
				Arguments.of("123456789012345@lid", "123456789012345@lid", null, "123456789012345@lid"),
				Arguments.of("123456789012345:7@lid", "123456789012345@lid", null, "123456789012345@lid"),
				Arguments.of("12345678@s.whatsapp.net", "12345678@s.whatsapp.net", "12345678", null),
				Arguments.of("1234567@s.whatsapp.net", null, null, null),
				Arguments.of("12345678901234567890@s.whatsapp.net", "12345678901234567890@s.whatsapp.net",
						"12345678901234567890", null),
				Arguments.of("123456789012345678901@s.whatsapp.net", null, null, null),
				Arguments.of("1".repeat(30) + "@lid", "1".repeat(30) + "@lid", null, "1".repeat(30) + "@lid"),
				Arguments.of("1".repeat(31) + "@lid", null, null, null),
				Arguments.of("0@s.whatsapp.net", null, null, null),
				Arguments.of("@lid", null, null, null),
				Arguments.of(":1@lid", null, null, null),
				Arguments.of("lixo@lid", null, null, null),
				Arguments.of("5500000000001:@s.whatsapp.net", null, null, null),
				Arguments.of(GRUPO, null, null, null),
				Arguments.of("status@broadcast", null, null, null),
				Arguments.of("5500000000001@S.WHATSAPP.NET", null, null, null),
				Arguments.of(" 5500000000001@s.whatsapp.net", null, null, null),
				Arguments.of("5500000000001@s.whatsapp.net\n", null, null, null),
				Arguments.of("٥٥١١٩٩٩٩٩@s.whatsapp.net", null, null, null),
				Arguments.of("", null, null, null),
				Arguments.of(null, null, null, null));
	}

	@ParameterizedTest
	@MethodSource("identidades")
	void ca03_7_identidade_telefone_e_lid_do_jid(String jid, String identidade, String telefone, String lid) {
		assertThat(Jids.identidade(jid)).as("identidade de " + jid).isEqualTo(identidade);
		assertThat(Jids.telefoneDoJid(jid)).as("telefone de " + jid).isEqualTo(telefone);
		assertThat(Jids.lidDoJid(jid)).as("lid de " + jid).isEqualTo(lid);
	}

	// --- limpar_nome (whatsapp.py:73-86) ---

	static Stream<Arguments> nomes() {
		return Stream.of(
				Arguments.of("  Maria   Silva ", "Maria Silva"),
				Arguments.of("Ana\nBob", "Ana Bob"),
				Arguments.of("Ana\u0000B", "Ana B"),
				Arguments.of("[x] (1234) Fulano:", "x 1234 Fulano"),
				Arguments.of("fulano: oi", "fulano oi"),
				Arguments.of("ＡＢＣ", "ABC"),
				Arguments.of("Bob​X", "Bob X"),
				Arguments.of("ㅤ", ""),
				Arguments.of("⠀", ""),
				Arguments.of("", ""),
				Arguments.of("   ", ""),
				Arguments.of("a".repeat(100), "a".repeat(60)),
				Arguments.of("João 😀", "João 😀"));
	}

	@ParameterizedTest
	@MethodSource("nomes")
	void ca03_7_limpar_nome(String entrada, String esperado) {
		assertThat(Jids.limparNome(entrada)).isEqualTo(esperado);
	}

	@Test
	void ca03_7_resolver_jid_nunca_devolve_invalido() {
		for (var chave : List.of("{\"remoteJid\":\"1@lid\",\"remoteJidAlt\":\"2@S.WHATSAPP.NET\"}",
				"{\"remoteJid\":\"1@s.whatsapp.net\\n\"}", "{\"remoteJid\":null,\"remoteJidAlt\":\"1@s.whatsapp.net\"}",
				"{\"remoteJid\":5,\"remoteJidAlt\":\"1@s.whatsapp.net\"}", "{\"remoteJid\":\"1@lid\",\"remoteJidAlt\":\"1@lid\"}",
				"{}")) {
			String jid = Jids.resolverJid(no(chave));
			assertThat(jid.isEmpty() || Jids.valido(jid)).as(chave + " -> " + jid).isTrue();
		}
		// port: test_resolver_jid_nunca_devolve_invalido
	}
}
