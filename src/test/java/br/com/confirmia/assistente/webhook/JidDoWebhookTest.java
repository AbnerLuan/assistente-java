package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA03.7 pelo webhook (PESSOAL): o jid resolvido chega ao tratador, e o que não dá para enderecar para o processamento. */
class JidDoWebhookTest extends BaseDeEventos {

	private static String corpo(String instancia, String key) {
		return "{\"event\":\"messages.upsert\",\"instance\":\"" + instancia + "\",\"data\":{\"key\":" + key
				+ ",\"pushName\":\"Fulano\",\"message\":{\"conversation\":\"oi\"},\"messageType\":\"conversation\"}}";
	}

	@Test
	void ca03_7_lid_usa_remote_jid_alt_e_a_conversa_e_a_do_telefone() {
		semearConversa(idDoPrincipal, JID_A);
		postar(principal(), corpo(principal(), "{\"remoteJid\":\"" + LID_A + "\",\"remoteJidAlt\":\"" + JID_A
				+ "\",\"fromMe\":false,\"id\":\"L1\"}"));
		esperarEntregas(1);
		esperarQuieto();
		var m = tratador.recebidas().getFirst();
		assertThat(m.jid()).isEqualTo(JID_A);
		assertThat(m.autor()).isEqualTo(JID_A);
		assertThat(contarConversas(idDoPrincipal, LID_A)).isZero();
		// port: test_lid_com_alt_de_conversa_autorizada_responde
	}

	@Test
	void ca03_7_lid_com_alt_de_jid_novo_vira_pendente_no_jid_do_telefone() {
		postar(principal(), corpo(principal(), "{\"remoteJid\":\"" + LID_A + "\",\"remoteJidAlt\":\"" + JID_B
				+ "\",\"fromMe\":false,\"id\":\"L2\"}"));
		org.awaitility.Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> contarConversas(idDoPrincipal, JID_B) == 1);
		esperarQuieto();
		assertThat(contarConversas(idDoPrincipal, LID_A)).isZero();
		assertThat(tratador.chamadas()).isZero();
	}

	@Test
	void ca03_7_remote_jid_valido_ignora_um_alt_forjado() {
		semearConversa(idDoPrincipal, JID_A);
		semearConversa(idDoPrincipal, JID_B);
		postar(principal(), corpo(principal(), "{\"remoteJid\":\"" + JID_A + "\",\"remoteJidAlt\":\"" + JID_B
				+ "\",\"fromMe\":false,\"id\":\"F1\"}"));
		esperarEntregas(1);
		esperarQuieto();
		assertThat(tratador.recebidas()).extracting(MensagemRecebida::jid).containsExactly(JID_A);
		// port: test_remote_jid_valido_ignora_alt
	}

	static Stream<Arguments> chavesQueParam() {
		var l = "100000000000001@lid";
		return Stream.of(
				"\"remoteJid\":\"status@broadcast\"",
				"\"remoteJid\":\"123@newsletter\"",
				"\"remoteJid\":\"@s.whatsapp.net\"",
				"\"remoteJid\":\"@g.us\"",
				"\"remoteJid\":\"@lid\"",
				"\"remoteJid\":\"s.whatsapp.net\"",
				"\"remoteJid\":\"abc@s.whatsapp.net\"",
				"\"remoteJid\":\"5500000000011@S.WHATSAPP.NET\"",
				"\"remoteJid\":\"5500000000011@s.whatsapp.net\\n\"",
				"\"remoteJid\":\" 5500000000011@s.whatsapp.net\"",
				"\"remoteJid\":\"5500000000011@s.whatsapp.net\\u200b\"",
				"\"remoteJid\":\"\\u0665\\u0665@s.whatsapp.net\"",
				"\"remoteJid\":\"123-456-789@g.us\"",
				"\"remoteJid\":\"5500000000011:12@s.whatsapp.net\"",
				"\"remoteJid\":null",
				"\"remoteJid\":5511",
				"\"remoteJid\":[\"x\"]",
				"\"remoteJid\":\"\"",
				"\"semRemoteJid\":1",
				"\"remoteJid\":\"" + l + "\"",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":null",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":\"" + l + "\"",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":\"@s.whatsapp.net\"",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":\"5500000000011@S.WHATSAPP.NET\"",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":\"5500000000011@s.whatsapp.net\\n\"",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":123",
				"\"remoteJid\":\"" + l + "\",\"remoteJidAlt\":[\"5500000000011@s.whatsapp.net\"]")
				.map(Arguments::of);
	}

	@ParameterizedTest
	@MethodSource("chavesQueParam")
	void ca03_7_jid_que_nao_da_para_enderecar_para_o_processamento_sem_pendente_nem_tratamento(String chave) {
		// a conversa autorizada existe: uma variante quase igual não pode ser confundida com ela
		semearConversa(idDoPrincipal, JID_A);
		postar(principal(), corpo(principal(), "{" + chave + ",\"fromMe\":false,\"id\":\"X-" + Math.abs(chave.hashCode()) + "\"}"));
		esperarQuieto();
		assertThat(tratador.chamadas()).as(chave).isZero();
		assertThat(contarConversas()).as("só a conversa semeada: " + chave).isEqualTo(1);
		// port: test_webhook_jid_vazio_nao_cria_pendente, test_lid_com_alt_invalido_ignorado, test_remote_jid_quase_valido_nao_vira_pendente
	}

	// --- grupo: autor ---

	static Stream<Arguments> participantes() {
		var o = JID_B;
		return Stream.of(
				Arguments.of("\"participant\":\"" + o + "\"", o),
				Arguments.of("\"participant\":\"999@lid\",\"participantAlt\":\"" + o + "\"", o),
				Arguments.of("\"participant\":\"999@lid\",\"participantAlt\":\"5500000000012@S.WHATSAPP.NET\"", ""),
				Arguments.of("\"participant\":\"999@lid\",\"participantAlt\":null", ""),
				Arguments.of("\"participant\":\"999@lid\",\"participantAlt\":5500000000012", ""),
				Arguments.of("\"participant\":\"999@lid\"", ""),
				Arguments.of("\"participant\":[\"x\"]", ""),
				Arguments.of("\"participant\":{\"jid\":\"" + o + "\"}", ""),
				Arguments.of("\"participant\":5500000000012", ""),
				Arguments.of("\"participant\":null", ""),
				Arguments.of("\"participant\":\"\"", ""),
				Arguments.of("\"participant\":\"" + GRUPO + "\"", ""),
				Arguments.of("\"participant\":\"5500000000012@s.whatsapp.net\\n\"", ""),
				Arguments.of("\"semParticipant\":1", ""));
	}

	@ParameterizedTest
	@MethodSource("participantes")
	void ca03_7_em_grupo_o_autor_vem_de_participant_e_autor_invalido_vira_vazio_sem_parar(String campos, String autor) {
		semearGrupo(idDoPrincipal, GRUPO);
		postar(principal(), corpo(principal(), "{\"remoteJid\":\"" + GRUPO + "\",\"fromMe\":false,\"id\":\"G1\"," + campos + "}"));
		esperarEntregas(1);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(1);
		var m = tratador.recebidas().getFirst();
		assertThat(m.jid()).isEqualTo(GRUPO);
		assertThat(m.autor()).as(campos).isEqualTo(autor);
		// port: test_participant_tipos_estranhos, test_participant_invalido_nao_e_gravado_como_autor
	}

	@ParameterizedTest
	@ValueSource(strings = {"5500000000012@s.whatsapp.net", "999@lid"})
	void ca03_7_em_conversa_individual_o_autor_e_o_proprio_jid_e_participant_e_ignorado(String participant) {
		semearConversa(idDoPrincipal, JID_A);
		postar(principal(), corpo(principal(), "{\"remoteJid\":\"" + JID_A + "\",\"fromMe\":false,\"id\":\"I1\",\"participant\":\""
				+ participant + "\"}"));
		esperarEntregas(1);
		assertThat(tratador.recebidas().getFirst().autor()).isEqualTo(JID_A);
	}

	@Test
	void ca03_7_grupo_novo_vira_pendente_como_grupo_mesmo_com_autor_invalido() {
		postar(principal(), corpo(principal(), "{\"remoteJid\":\"" + GRUPO + "\",\"fromMe\":false,\"id\":\"G2\",\"participant\":\"lixo\"}"));
		org.awaitility.Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> contarConversas(idDoPrincipal, GRUPO) == 1);
		esperarQuieto();
		assertThat(jdbc.sql("SELECT tipo_jid FROM conversa WHERE jid = ?").param(GRUPO).query(String.class).single())
				.isEqualTo("grupo");
		assertThat(tratador.chamadas()).isZero();
	}
}
