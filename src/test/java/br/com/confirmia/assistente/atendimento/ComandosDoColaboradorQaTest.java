package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.canal.BaseDeEnvio.Msg;
import br.com.confirmia.assistente.nucleo.TravasDeEnvio;

/**
 * QA da 13b: o que sobrou do {@code test_qa_spec27_ataques.py} e do {@code test_spec27_comandos.py} mais os ataques de vazio, limite,
 * unicode, concorrência e gateway fora do ar contra o número de comandos, e o CA13.40 com asserção direta (a Evolution falsa segura o
 * sendText enquanto outra thread espera o lock da conversa). Telefones sintéticos 5500000000NNN.
 */
@Timeout(600)
class ComandosDoColaboradorQaTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	static final String AUTORIZADO = "5500000000031";
	static final String AUTORIZADO_JID = AUTORIZADO + SUFIXO;
	static final String DESCONHECIDO_JID = "5500000000099" + SUFIXO;
	static final String GRUPO_QA = "120363000000000027@g.us";
	static final String LID_CMD = "998800000099@lid";
	static final String TEXTO = "adiciona na lista: tarefa qa";

	@Autowired
	ComandosDoColaborador comandosDoColaborador;
	@Autowired
	TravasDeEnvio travas;

	@BeforeEach
	void numeroDeComandos() {
		config(numA, "papel", "comandos", "comandos_autorizados_json", "[\"" + AUTORIZADO + "\"]");
	}

	@AfterEach
	void limpar() {
		jdbc.sql("DROP TRIGGER IF EXISTS qa_quebra_abertura").update();
		evo.antesDeResponderSendText(null);
		evo.curar("sendtext");
		gwFalso.religar();
	}

	// --- ajudas ---

	private void diz(String jid, String id, String texto) {
		postar("atend-a", msg(jid, id).texto(texto).push("Colaborador Teste"));
	}

	private Map<String, Object> linhaDoComando(String waMsgId) {
		return jdbc.sql("SELECT * FROM atendimento_comando WHERE wa_msg_id = ?").param(waMsgId).query().listOfRows().stream().findFirst().orElse(null);
	}

	private void esperarConcluido(String waMsgId) {
		esperarAte(() -> linhaDoComando(waMsgId) != null && linhaDoComando(waMsgId).get("concluido_em") != null, 40);
	}

	private void esperarTodosConcluidos(int total) {
		esperarAte(() -> contar("atendimento_comando", "") == total && contar("atendimento_comando", "concluido_em IS NULL") == 0, 120);
	}

	private List<String> respostas() {
		return envios().stream().map(e -> e.text()).toList();
	}

	private void nada() {
		assertThat(contar("atendimento_comando", "")).isZero();
		assertThat(totalDeConversas()).isZero();
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	private String enviarComando(String jid, String waMsgId, String texto) {
		int antes = gwFalso.integracoes().size();
		diz(jid, waMsgId, texto);
		esperarAte(() -> gwFalso.integracoes().size() > antes, 30);
		String id = String.valueOf(gwFalso.integracoes().get(antes).envelope().get("idPedido"));
		esperarRecibo(id);
		return id;
	}

	private void semearComandoAberto(String waMsgId, int segundosAtras) {
		jdbc.sql("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) "
				+ "VALUES (?, ?, ?, ?, 'corporativo', 'texto', ?, ?)")
			.params(numA, waMsgId, B_JID, B_TEL, UUID.randomUUID().toString(), agoraMais(-segundosAtras)).update();
	}

	// --- remetente forjado ---

	static Stream<Arguments> remetentesForjados() {
		return Stream.of(
				forja("sufixo_de_aparelho", m -> m.chave("remoteJid", B_TEL + ":7" + SUFIXO)),
				forja("espaco_antes", m -> m.chave("remoteJid", " " + B_JID)),
				forja("espaco_depois", m -> m.chave("remoteJid", B_JID + " ")),
				forja("dominio_em_caixa_alta", m -> m.chave("remoteJid", B_TEL + SUFIXO.toUpperCase())),
				forja("dominio_parecido", m -> m.chave("remoteJid", B_JID + ".example.com")),
				forja("mais", m -> m.chave("remoteJid", "+" + B_JID)),
				forja("grupo_com_participante", m -> m.chave("remoteJid", GRUPO_QA).participant(B_JID)),
				forja("grupo_antigo_com_participante", m -> m.chave("remoteJid", B_TEL + "-1700000000@g.us").participant(B_JID)),
				forja("lid_com_os_digitos", m -> m.chave("remoteJid", B_TEL + "@lid")),
				forja("lid_alt_vazio", m -> m.chave("remoteJid", B_TEL + "@lid").remoteJidAlt("")),
				forja("lid_alt_lid", m -> m.chave("remoteJid", B_TEL + "@lid").remoteJidAlt(B_TEL + "@lid")),
				forja("broadcast", m -> m.chave("remoteJid", "status@broadcast").participant(B_JID)),
				forja("vazio", m -> m.chave("remoteJid", "")),
				forja("nulo", m -> m.chave("remoteJid", null)),
				forja("lista", m -> m.chave("remoteJid", List.of("lista"))),
				forja("inteiro", m -> m.chave("remoteJid", Long.parseLong(B_TEL))),
				forja("participante_num_chat_individual", m -> m.chave("remoteJid", DESCONHECIDO_JID).participant(B_JID)),
				forja("alt_num_chat_individual", m -> m.chave("remoteJid", DESCONHECIDO_JID).remoteJidAlt(B_JID)));
	}

	private static Arguments forja(String nome, UnaryOperator<Msg> f) {
		return Arguments.of(nome, f);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_remetente_forjado_e_ignorado
	@ParameterizedTest(name = "{0}")
	@MethodSource("remetentesForjados")
	void ca13_33_qa_remetente_forjado_e_ignorado(String nome, UnaryOperator<Msg> forja) {
		postar("atend-a", forja.apply(msg(B_JID, "FORJ-" + nome).texto(TEXTO).push("Forjado")));
		aquietarAtendimento();
		nada();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_lid_com_remote_jid_alt_do_corporativo_e_aceito
	@Test
	void ca13_33_qa_o_lid_com_o_telefone_do_corporativo_em_remote_jid_alt_vale_e_a_resposta_vai_ao_telefone() throws Exception {
		postar("atend-a", msg("998877665544@lid", "LID-1").remoteJidAlt(B_JID).texto(TEXTO).push("Colaborador Teste"));
		esperarAte(() -> gwFalso.integracoes().size() == 1, 30);
		String id = String.valueOf(gwFalso.envelopes().getFirst().get("idPedido"));
		esperarRecibo(id);
		enviarRetorno(id, Map.of("mensagens", List.of("pelo telefone")));
		esperarConcluido("LID-1");
		assertThat(linhaDoComando("LID-1").get("remetente")).isEqualTo(B_TEL);
		assertThat(gwFalso.envelopes().getFirst().get("numeroRemetente")).isEqualTo(B_TEL);
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().number()).contains(B_TEL).doesNotContain("lid");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_telefone_parecido_nao_passa
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "55000000000220", "550000000002", "00000000022", "5543911110000", "5542811110000", "10000000000022", "55000000000311" })
	void ca13_33_qa_telefone_parecido_nao_passa(String telefone) {
		diz(telefone + SUFIXO, "PAR-" + telefone, TEXTO);
		aquietarAtendimento();
		nada();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_envio_em_curso_de_outro_numero_para_o_de_comandos_e_ignorado / test_qa27_envio_em_curso_com_outro_texto_nao_bloqueia
	@Test
	void ca13_33_qa_envio_em_curso_com_o_mesmo_texto_e_ignorado_e_com_outro_texto_nao_bloqueia() throws Exception {
		travas.comTrava(A_JID, numB, TEXTO, () -> {
			diz(B_JID, "TRV-1", TEXTO);
			// o webhook é tratado em outra thread: a trava só pode soltar depois de o INFO do descarte sair
			esperarAte(() -> log.tem("INFO", "Mensagem TRV-1 enviada por outro número do bot ao número de comandos (instância atend-a): ignorada"), 20);
			return null;
		});
		aquietarAtendimento();
		nada();
		travas.comTrava(A_JID, numB, "outro texto", () -> {
			diz(B_JID, "TRV-2", TEXTO);
			esperarAte(() -> gwFalso.integracoes().size() == 1, 30);
			return null;
		});
		String id = String.valueOf(gwFalso.envelopes().getFirst().get("idPedido"));
		esperarRecibo(id);
		enviarRetorno(id, Map.of("mensagens", List.of("ok")));
		esperarConcluido("TRV-2");
		assertThat(respostas()).containsExactly("ok");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_resposta_do_numero_de_comandos_nao_volta_como_comando_nem_conversa
	@Test
	void ca13_33_qa_a_resposta_do_numero_de_comandos_nao_volta_como_comando_nem_como_conversa() throws Exception {
		String id = enviarComando(B_JID, "LOOP-1", TEXTO);
		enviarRetorno(id, Map.of("mensagens", List.of("feito mesmo")));
		esperarConcluido("LOOP-1");
		String idResposta = jdbc.sql("SELECT wa_msg_id FROM mensagem_enviada WHERE numero_id = ? ORDER BY rowid DESC LIMIT 1").param(numA)
			.query(String.class).single();
		postar("atend-a", msg(B_JID, idResposta).deMim().texto("feito mesmo"));
		postar("atend-a", msg(B_JID, idResposta).texto("feito mesmo"));
		postar("atend-a", msg(B_JID, "LOOP-2").deMim().texto("o colaborador digitou"));
		postar("atend-b", msg(A_JID, "LOOP-3").texto("oi, comandos"));
		postar("atend-b", msg(A_JID, "LOOP-4").deMim().texto("o colaborador digitou"));
		aquietarAtendimento();
		assertThat(contar("atendimento_comando", "")).isEqualTo(1);
		assertThat(gwFalso.integracoes()).hasSize(1);
		assertThat(totalDeConversas()).as("nem o eco nem o chat com o número de comandos viram conversa").isZero();
		assertThat(respostas()).containsExactly("feito mesmo");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_chat_com_o_numero_de_comandos_sem_o_nono_digito_no_corporativo / test_qa27_chat_com_o_numero_de_comandos_pelo_lid_no_corporativo
	@Test
	void ca13_33_qa_o_chat_com_o_numero_de_comandos_sem_o_nono_digito_ou_pelo_lid_no_corporativo_nao_vira_conversa() {
		String com9 = "5542933330000";
		jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(com9, numA).update();
		String sem9 = com9.substring(0, 4) + com9.substring(5) + SUFIXO;
		postar("atend-b", msg(sem9, "NONO-1").texto("resposta do comando"));
		postar("atend-b", msg(sem9, "NONO-2").deMim().texto("o colaborador digitou"));
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID_CMD, numA).update();
		postar("atend-b", msg(LID_CMD, "NONO-3").remoteJidAlt(com9 + SUFIXO).texto("oi"));
		postar("atend-b", msg(LID_CMD, "NONO-4").texto("oi pelo lid sem alt"));
		aquietarAtendimento();
		assertThat(totalDeConversas()).isZero();
	}

	// --- recuperação ---

	// port: test_qa_spec27_ataques.py::test_qa27_recuperar_com_canal_falhando_conclui_sem_excecao
	@Test
	void ca13_41_qa_recuperar_com_o_canal_falhando_conclui_com_resposta_falhou() {
		semearComandoAberto("RECF-1", 10);
		evo.falhar("sendtext", "500");
		comandosDoColaborador.recuperar();
		assertThat(linhaDoComando("RECF-1").get("resposta")).isEqualTo("falhou");
		assertThat(linhaDoComando("RECF-1").get("concluido_em")).isNotNull();
		assertThat(linhaDoComando("RECF-1").get("desfecho")).isEqualTo("interrompido");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_recuperar_nao_mexe_nos_comandos_deste_processo
	@Test
	void ca13_41_qa_recuperar_nao_mexe_nos_comandos_que_este_processo_ainda_espera() throws Exception {
		String id = enviarComando(B_JID, "PROC-1", TEXTO);
		assertThat(comandosDoColaborador.recuperarContando()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(linhaDoComando("PROC-1").get("concluido_em")).isNull();
		enviarRetorno(id, Map.of("mensagens", List.of("segue")));
		esperarConcluido("PROC-1");
		assertThat(linhaDoComando("PROC-1").get("desfecho")).isEqualTo("responder");
		assertThat(respostas()).containsExactly("segue");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_cancelado_no_envio_nao_repete_na_subida
	@Test
	void ca13_41_qa_cancelado_no_meio_do_envio_nao_repete_a_resposta_na_subida() throws Exception {
		// Conta os pedidos que CHEGAM ao servidor falso (o registro em chamadas() do pedido em voo é assíncrono e, se o
		// cliente foi cancelado, pode até nem acontecer: não serve de base de contagem).
		var chegaram = new java.util.concurrent.atomic.AtomicInteger();
		evo.antesDeResponderSendText((pedido, idDaResposta) -> {
			if (chegaram.incrementAndGet() == 1) {
				Thread.sleep(3000);
			}
		});
		String id = enviarComando(B_JID, "CANC-1", TEXTO);
		enviarRetorno(id, Map.of("mensagens", List.of("lenta")));
		esperarAte(() -> "enviando".equals(linhaDoComando("CANC-1").get("resposta")), 20);
		esperarAte(() -> chegaram.get() == 1, 20);
		comandosDoColaborador.encerrar();
		comandosDoColaborador.recuperar();
		assertThat(chegaram.get()).as("a subida não manda de novo").isEqualTo(1);
		assertThat(evo.chamadas("sendtext")).as("a subida não manda de novo").hasSizeLessThanOrEqualTo(1);
		evo.antesDeResponderSendText(null);
		assertThat(linhaDoComando("CANC-1").get("resposta")).isEqualTo("enviando");
		assertThat(linhaDoComando("CANC-1").get("concluido_em")).isNotNull();
		assertThat(gwFalso.integracoes()).hasSize(1);
	}

	// --- limite por hora ---

	private void lote(String jid, String prefixo, int n) {
		int antes = contar("atendimento_comando", "");
		for (int i = 1; i <= n; i++) {
			diz(jid, prefixo + i, "adiciona na lista: " + prefixo + i);
		}
		esperarTodosConcluidos(antes + n);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_limite_exato_30_passam_31_avisa_e_janela_desliza
	@Test
	void ca13_35_qa_a_janela_de_uma_hora_desliza_e_o_outro_remetente_nao_e_afetado() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		lote(B_JID, "J1-", 30);
		assertThat(gwFalso.integracoes()).hasSize(30);
		relogio.avancar(Duration.ofMinutes(59).plusSeconds(59));
		lote(B_JID, "J2-", 1);
		assertThat(gwFalso.integracoes()).as("o 31º, 59 min 59 s depois: LIMITE").hasSize(30);
		assertThat(respostas().getLast()).isEqualTo(ComandosDoColaborador.LIMITE);
		lote(AUTORIZADO_JID, "J3-", 1);
		assertThat(gwFalso.integracoes()).as("outro remetente passa").hasSize(31);
		relogio.avancar(Duration.ofSeconds(2));
		lote(B_JID, "J4-", 1);
		assertThat(gwFalso.integracoes()).as("1 h e 1 s depois dos 30: a janela só tem o do LIMITE").hasSize(32);
		assertThat(contar("atendimento_comando", "desfecho = 'limite'")).isEqualTo(1);
		assertThat(contar("atendimento_comando", "desfecho = 'limite_ignorado'")).isZero();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_limite_conta_tambem_as_respostas_fixas
	@Test
	void ca13_35_qa_as_respostas_fixas_tambem_contam_para_o_limite() {
		for (int i = 1; i <= 30; i++) {
			postar("atend-a", msg(B_JID, "STK-" + i).cru(Map.of("stickerMessage", Map.of()), "stickerMessage").push("Colaborador Teste"));
		}
		esperarTodosConcluidos(30);
		diz(B_JID, "STK-T1", TEXTO);
		diz(B_JID, "STK-T2", TEXTO);
		esperarTodosConcluidos(32);
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(respostas().getLast()).isEqualTo(ComandosDoColaborador.LIMITE);
		assertThat(respostas()).hasSize(31);
		assertThat(contar("atendimento_comando", "desfecho = 'limite_ignorado'")).isEqualTo(1);
	}

	// --- prazo e gateway fora do ar ---

	// port: test_qa_spec27_ataques.py::test_qa27_recibo_lento_alem_do_prazo
	@Test
	void ca13_37_qa_recibo_que_demora_alem_do_prazo_responde_falha_uma_vez() {
		gwFalso.proxima((t, e) -> t.calar(15));
		diz(B_JID, "LENTO-1", TEXTO);
		esperarConcluido("LENTO-1");
		assertThat(linhaDoComando("LENTO-1").get("desfecho")).isEqualTo("falha");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_gateway_fora_do_ar
	@Test
	void ca13_37_qa_gateway_calado_ou_com_a_conexao_cortada_ou_com_500_responde_falha_uma_vez_com_o_mesmo_id_de_pedido() {
		int n = 0;
		for (GatewayFalso.RespostaDeIntegracao r : List.<GatewayFalso.RespostaDeIntegracao>of((t, e) -> t.calar(15),
				(t, e) -> t.cortarNoMeio(1000, new byte[10]), (t, e) -> t.responder(500, "{\"erro\":\"interno\"}"))) {
			n++;
			gwFalso.zerar();
			gwFalso.proxima(r);
			gwFalso.proxima(r);
			String wa = "FORA-" + n;
			diz(B_JID, wa, TEXTO);
			esperarConcluido(wa);
			var linha = linhaDoComando(wa);
			assertThat(linha.get("desfecho")).as(wa).isEqualTo("falha");
			assertThat(linha.get("erro")).as(wa).isNotNull();
			assertThat(gwFalso.envelopes().stream().map(e -> e.get("idPedido")).distinct()).as("a nova tentativa leva o mesmo idPedido").hasSize(1);
		}
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA, ComandosDoColaborador.FALHA, ComandosDoColaborador.FALHA);
		assertThat(contar("atendimento_comando", "")).isEqualTo(3);
	}

	// --- idempotência ---

	// port: test_qa_spec27_ataques.py::test_qa27_mesmo_key_id_em_outro_numero_e_repetido_depois
	@Test
	void ca13_38_qa_o_mesmo_key_id_em_outro_numero_nao_atrapalha_e_repetido_depois_nao_vira_outro_comando() throws Exception {
		postar("atend-b", msg(CLI, "MESMOID").texto("oi"));
		String id = enviarComando(B_JID, "MESMOID", TEXTO);
		enviarRetorno(id, Map.of("mensagens", List.of("um só")));
		esperarConcluido("MESMOID");
		diz(B_JID, "MESMOID", TEXTO);
		aquietarAtendimento();
		assertThat(contar("atendimento_comando", "")).isEqualTo(1);
		assertThat(gwFalso.integracoes()).hasSize(1);
		assertThat(envios().stream().filter(e -> "atend-a".equals(e.instancia())).map(e -> e.text()).toList()).containsExactly("um só");
	}

	// --- texto e unicode ---

	// port: test_qa_spec27_ataques.py::test_qa27_unicode_vai_intacto_ao_gateway
	@ParameterizedTest(name = "{0}")
	@MethodSource("textosEstranhos")
	void ca13_36_qa_unicode_e_limite_de_4000_pontos_de_codigo_vao_intactos_ao_gateway(String nome, String texto) throws Exception {
		String id = enviarComando(B_JID, "UNI-" + nome, texto);
		assertThat(gwFalso.envelopes().getFirst().get("mensagem")).isEqualTo(texto.strip());
		enviarRetorno(id, Map.of());
		esperarConcluido("UNI-" + nome);
		assertThat(linhaDoComando("UNI-" + nome).get("desfecho")).isEqualTo("responder");
	}

	static Stream<Arguments> textosEstranhos() {
		return Stream.of(Arguments.of("acentos", "tarefa com acentuação ção ã é"), Arguments.of("emoji", "emoji 🎉👍🏽 tarefa"),
				Arguments.of("rtl", "مهمة جديدة RTL עברית"), Arguments.of("nulo", "nulo\u0000no meio"), Arguments.of("4000_ascii", "z".repeat(4000)),
				Arguments.of("4000_emoji", "😀".repeat(4000)), Arguments.of("zwsp_nao_e_espaco_no_python", "\u200B"), Arguments.of("combinantes", "e\u0301".repeat(100) + "\u202e fim"));
	}

	// ataque: 4001 pontos de código é LONGA mesmo que o texto seja curto em unidades UTF-16 (e 4000 emoji = 8000 unidades não é)
	@Test
	void ca13_34_qa_o_limite_de_4000_conta_pontos_de_codigo_e_nao_unidades_utf16() {
		diz(B_JID, "LIM-EMO-1", "😀".repeat(4001));
		esperarConcluido("LIM-EMO-1");
		assertThat(linhaDoComando("LIM-EMO-1").get("desfecho")).isEqualTo("longa");
		assertThat(gwFalso.integracoes()).isEmpty();
	}

	// ataque: surrogate solto (UTF-16 inválido) no texto não derruba o webhook nem deixa o comando aberto
	@Test
	void ca13_36_qa_surrogate_solto_no_texto_nao_derruba_nem_deixa_o_comando_aberto() throws Exception {
		diz(B_JID, "SURR-1", "antes \uD83D depois");
		esperarConcluido("SURR-1");
		assertThat(linhaDoComando("SURR-1")).isNotNull();
		assertThat(contar("atendimento_comando", "concluido_em IS NULL")).isZero();
		assertThat(log.tudo()).doesNotContain("antes");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_texto_vazio_ou_so_espacos_nao_vira_comando
	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "\n\t ", "\u00A0" })
	void ca13_34_qa_texto_vazio_ou_so_espacos_nao_vira_comando(String texto) {
		diz(B_JID, "VAZ-" + texto.length() + (int) (texto.isEmpty() ? 0 : texto.charAt(0)), texto);
		aquietarAtendimento();
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(envios().stream().filter(e -> "atend-a".equals(e.instancia())).toList().size()).isLessThanOrEqualTo(1);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_payload_malformado_no_numero_de_comandos
	@ParameterizedTest
	@ValueSource(strings = { "null", "[]", "5", "\"texto\"", "{\"key\":null}", "{\"key\":[],\"message\":{\"conversation\":\"x\"}}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":\"MAL1\"},\"message\":null,\"messageType\":\"conversation\"}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":\"MAL2\"},\"message\":{\"conversation\":5},\"messageType\":\"conversation\"}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":\"MAL3\"},\"message\":{\"conversation\":\"x\"},\"messageType\":[\"lista\"]}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":\"MAL4\"},\"message\":{\"reactionMessage\":{\"text\":\"x\"}},\"messageType\":\"reactionMessage\"}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":\"MAL5\"},\"message\":{\"protocolMessage\":{}},\"messageType\":\"protocolMessage\"}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":\"MAL6\"},\"message\":{\"audioMessage\":\"nao e dict\"},\"messageType\":\"audioMessage\"}",
			"{\"key\":{\"remoteJid\":\"@B@\",\"id\":123},\"message\":{\"conversation\":\"x\"},\"messageType\":\"conversation\"}" })
	void ca13_34_qa_payload_malformado_no_numero_de_comandos_nunca_falha_para_a_evolution(String data) {
		String json = "{\"event\":\"messages.upsert\",\"data\":" + data.replace("@B@", B_JID) + "}";
		var r = postarJson("atend-a", json);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		aquietarAtendimento();
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(totalDeConversas()).isZero();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_texto_nao_vaza_nos_erros
	@Test
	void ca13_42_qa_o_texto_do_comando_nao_vaza_nos_erros_do_gateway_nem_para_o_banco_o_log_ou_a_resposta() throws Exception {
		String marca = "MARCATEXTO27";
		gwFalso.proxima((t, e) -> t.responder(400, "{\"erro\":\"mensagem invalida: " + e.get("mensagem") + "\"}"));
		gwFalso.proxima((t, e) -> t.responder(200, gwFalso.recibo(e, "X " + e.get("mensagem"), Map.of())));
		diz(B_JID, "VAZA-1", "faz isso " + marca + "-1");
		esperarConcluido("VAZA-1");
		diz(B_JID, "VAZA-2", "faz isso " + marca + "-2");
		esperarConcluido("VAZA-2");
		String id = enviarComando(B_JID, "VAZA-3", "faz isso " + marca + "-3");
		enviarRetorno(id, Map.of("status", "FALHA_IA", "acao", GatewayFalso.APAGAR, "mensagens", GatewayFalso.APAGAR, "motivo", "eco " + marca + "-3"));
		esperarConcluido("VAZA-3");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA, ComandosDoColaborador.FALHA, ComandosDoColaborador.FALHA);
		assertThat(tudoDoBanco() + log.tudo() + respostas()).doesNotContain(marca).doesNotContain("Colaborador Teste");
	}

	// port: test_spec27_comandos.py::test_v1_erro_ao_abrir_o_comando_responde_falha_uma_vez / test_qa_spec27_ataques.py::test_qa27_texto_nao_vaza_quando_estoura_excecao
	@Test
	void ca13_40_qa_excecao_ao_abrir_o_comando_responde_falha_uma_vez_sem_gateway_e_sem_texto_no_log() {
		jdbc.sql("CREATE TRIGGER qa_quebra_abertura BEFORE UPDATE OF id_pedido ON atendimento_comando BEGIN "
				+ "SELECT RAISE(ABORT, 'database is locked MARCA27'); END").update();
		diz(B_JID, "ABRE-1", "faz isso MARCATEXTO27");
		esperarConcluido("ABRE-1");
		var linha = linhaDoComando("ABRE-1");
		assertThat(linha.get("desfecho")).isEqualTo("falha");
		assertThat(linha.get("erro")).isEqualTo("interno");
		assertThat(linha.get("resposta")).isEqualTo("enviada");
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA);
		assertThat(comandosDoColaborador.emEspera()).isZero();
		assertThat(log.tudo()).doesNotContain("database is locked").doesNotContain("MARCA27").doesNotContain("MARCATEXTO27");
	}

	// --- CA13.40: asserção direta ---

	// port: test_spec27_comandos.py::test_ca27_8_envio_sob_o_lock
	@Test
	void ca13_40_a_evolution_segura_o_envio_e_quem_pega_o_lock_depois_ja_ve_a_mensagem_enviada_gravada() throws Exception {
		String id = enviarComando(B_JID, "LOCKQ-1", TEXTO);
		AtomicBoolean viuAntes = new AtomicBoolean();
		AtomicInteger gravadasNoHook = new AtomicInteger(-1);
		evo.antesDeResponderSendText((pedido, idDaResposta) -> {
			// o POST já chegou na Evolution: o lock é do comando e a mensagem_enviada ainda não existe
			viuAntes.set(locks.ocupado(numA, B_JID));
			gravadasNoHook.set(contar("mensagem_enviada", "numero_id = ?", numA));
			Thread.sleep(700);
		});
		enviarRetorno(id, Map.of("mensagens", List.of("com lock até gravar")));
		esperarAte(() -> evo.chamadas("sendtext").size() == 1, 20);
		assertThat(locks.ocupado(numA, B_JID)).as("durante o envio o lock é do comando").isTrue();
		int gravadasAoPegarOLock = locks.comLock(numA, B_JID, () -> contar("mensagem_enviada", "numero_id = ?", numA));
		assertThat(viuAntes.get()).isTrue();
		assertThat(gravadasNoHook.get()).as("na Evolution ainda não gravou").isZero();
		assertThat(gravadasAoPegarOLock).as("ao soltar o lock a mensagem_enviada já está gravada").isEqualTo(1);
		esperarConcluido("LOCKQ-1");
		assertThat(linhaDoComando("LOCKQ-1").get("resposta")).isEqualTo("enviada");
	}

	// ataque: o lock da conversa não segura a espera do gateway: outro webhook do mesmo remetente passa enquanto o primeiro espera
	@Test
	void ca13_40_qa_a_segunda_mensagem_do_mesmo_remetente_passa_enquanto_a_primeira_espera_o_gateway() throws Exception {
		String id1 = enviarComando(B_JID, "ESP-1", "adiciona na lista: primeira");
		String id2 = enviarComando(B_JID, "ESP-2", "adiciona na lista: segunda");
		assertThat(id1).isNotEqualTo(id2);
		enviarRetorno(id2, Map.of("mensagens", List.of("r2")));
		esperarConcluido("ESP-2");
		assertThat(linhaDoComando("ESP-1").get("concluido_em")).isNull();
		enviarRetorno(id1, Map.of("mensagens", List.of("r1")));
		esperarConcluido("ESP-1");
		assertThat(respostas()).containsExactly("r2", "r1");
	}

	// ataque: 40 remetentes em paralelo, com os autorizados na lista: um comando por mensagem, sem perder nem duplicar
	@Test
	void ca13_38_qa_vinte_e_cinco_comandos_de_remetentes_diferentes_em_paralelo_nao_se_misturam() throws Exception {
		List<String> telefones = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			telefones.add("55000000" + String.format("%05d", 50000 + i));
		}
		config(numA, "comandos_autorizados_json", "[" + String.join(",", telefones.stream().map(t -> "\"" + t + "\"").toList()) + "]");
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			int n = i;
			tarefas.add(() -> {
				diz(telefones.get(n) + SUFIXO, "PAR25-" + n, "adiciona na lista: p" + n);
				return null;
			});
		}
		emParalelo(tarefas);
		esperarTodosConcluidos(25);
		assertThat(contar("atendimento_comando", "desfecho = 'nao_liberado'")).isEqualTo(25);
		assertThat(contar("atendimento_comando", "resposta = 'enviada'")).isEqualTo(25);
		assertThat(envios().stream().map(e -> e.number()).distinct().count()).isEqualTo(25);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_cancelado_no_envio_nao_repete_na_subida (a borda do revisor: ComandosDoColaborador.java:296-305)
	@Test
	void ca13_41_qa_desligamento_durante_o_enviar_texto_deixa_enviando_sem_concluir_e_a_subida_marca_interrompido() throws Exception {
		evo.antesDeResponderSendText((pedido, idDaResposta) -> Thread.sleep(3000));
		String id = enviarComando(B_JID, "BORDA-1", TEXTO);
		enviarRetorno(id, Map.of("mensagens", List.of("lenta")));
		esperarAte(() -> "enviando".equals(linhaDoComando("BORDA-1").get("resposta")), 20);
		comandosDoColaborador.encerrar();
		var depoisDoDesligamento = linhaDoComando("BORDA-1");
		assertThat(depoisDoDesligamento.get("resposta")).as("o cancelamento não vira 'falhou'").isEqualTo("enviando");
		assertThat(depoisDoDesligamento.get("concluido_em")).as("fica em aberto para a subida").isNull();
		evo.antesDeResponderSendText(null);
		comandosDoColaborador.recuperar();
		var depoisDaSubida = linhaDoComando("BORDA-1");
		assertThat(depoisDaSubida.get("desfecho")).isEqualTo("interrompido");
		assertThat(depoisDaSubida.get("concluido_em")).isNotNull();
		assertThat(depoisDaSubida.get("resposta")).isEqualTo("enviando");
	}
}
