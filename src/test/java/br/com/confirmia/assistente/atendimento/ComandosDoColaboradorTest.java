package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA13.33 a CA13.42: o colaborador manda o comando ao número com papel 'comandos' (atend-a), o bot o repassa ao {@link GatewayFalso} e
 * responde pelo mesmo número, na Evolution falsa. Os colaboradores são sintéticos (5500000000NNN): o corporativo é o atend-b (telefone
 * 5500000000022) e os autorizados vêm da config do número de comandos.
 */
@Timeout(300)
class ComandosDoColaboradorTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	static final String AUTORIZADO = "5500000000031";
	static final String AUTORIZADO_JID = AUTORIZADO + SUFIXO;
	static final String DESCONHECIDO_JID = "5500000000099" + SUFIXO;

	@Autowired
	ComandosDoColaborador comandosDoColaborador;

	@BeforeEach
	void numeroDeComandos() {
		config(numA, "papel", "comandos", "comandos_autorizados_json", "[\"" + AUTORIZADO + "\"]");
	}

	// --- ajudas ---

	private void diz(String jid, String id, String texto) {
		postar("atend-a", msg(jid, id).texto(texto).push("Colaborador Teste"));
	}

	private Map<String, Object> linhaDoComando(String waMsgId) {
		return jdbc.sql("SELECT * FROM atendimento_comando WHERE wa_msg_id = ?").param(waMsgId).query().listOfRows().stream().findFirst().orElse(null);
	}

	private void esperarConcluido(String waMsgId) {
		esperarAte(() -> linhaDoComando(waMsgId) != null && linhaDoComando(waMsgId).get("concluido_em") != null, 30);
	}

	private List<String> respostas() {
		return envios().stream().map(e -> e.text()).toList();
	}

	private void nadaNoBancoDeComandos() {
		assertThat(contar("atendimento_comando", "")).isZero();
		assertThat(totalDeConversas()).isZero();
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	/** Um comando de texto aceito, até o gateway receber: devolve o idPedido do envelope. */
	private String enviarComando(String jid, String waMsgId, String texto) {
		int antes = gwFalso.integracoes().size();
		diz(jid, waMsgId, texto);
		esperarAte(() -> gwFalso.integracoes().size() > antes, 30);
		String id = String.valueOf(gwFalso.integracoes().get(antes).envelope().get("idPedido"));
		esperarRecibo(id);
		return id;
	}

	// --- CA13.33 remetente ---

	// port: test_spec27_comandos.py::test_ca27_3_8_texto_do_corporativo / test_ca27_4_autorizado
	@Test
	void ca13_33_o_corporativo_e_o_autorizado_viram_comando_com_a_origem_certa() throws Exception {
		String idA = enviarComando(B_JID, "CMD-1", "adiciona na lista: teste 01");
		enviarRetorno(idA, Map.of("mensagens", List.of("Anotado.")));
		esperarConcluido("CMD-1");
		String idB = enviarComando(AUTORIZADO_JID, "CMD-2", "adiciona na lista: teste 02");
		enviarRetorno(idB, Map.of("mensagens", List.of("Anotado também.")));
		esperarConcluido("CMD-2");
		assertThat(linhaDoComando("CMD-1").get("origem")).isEqualTo("corporativo");
		assertThat(linhaDoComando("CMD-2").get("origem")).isEqualTo("autorizado");
		assertThat(linhaDoComando("CMD-1").get("remetente")).isEqualTo(B_TEL);
		assertThat(linhaDoComando("CMD-1").get("desfecho")).isEqualTo("responder");
		assertThat(respostas()).containsExactly("Anotado.", "Anotado também.");
		assertThat(envios().get(0).number()).contains(B_TEL);
		assertThat(totalDeConversas()).as("o chat com o número de comandos nunca é conversa").isZero();
	}

	// port: test_spec27_comandos.py::test_ca27_5_desconhecido / test_qa_spec27_ataques.py::test_qa27_corporativo_desativado_ou_sem_telefone_nao_vale / test_qa27_o_proprio_numero_de_comandos_nao_e_corporativo
	@Test
	void ca13_33_o_desconhecido_o_proprio_numero_e_o_corporativo_desativado_ou_sem_telefone_sao_ignorados_sem_linha_no_banco() {
		long inativo = semearNumero("atend-c", "Inativo", 0, 0, "conectado", "5500000000024", null);
		long semTel = semearNumero("atend-d", "Sem telefone", 0, 1, "conectado", null, null);
		diz(DESCONHECIDO_JID, "CMD-X1", "adiciona na lista: teste 03");
		diz("5500000000024" + SUFIXO, "CMD-X2", "adiciona na lista: teste 04");
		diz(A_JID, "CMD-X3", "adiciona na lista: teste 05");
		diz("5500000000098" + SUFIXO, "CMD-X4", "adiciona na lista: teste 06");
		aquietarAtendimento();
		nadaNoBancoDeComandos();
		assertThat(log.tem("INFO", "Comando ignorado na instância atend-a: remetente_desconhecido")).as(log.tudo()).isTrue();
		assertThat(log.tudo()).doesNotContain("5500000000099").doesNotContain("5500000000024").doesNotContain("Colaborador Teste")
			.doesNotContain("adiciona na lista");
		assertThat(inativo).isNotEqualTo(semTel);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_autorizados_num_numero_de_atendimento_nao_valem
	@Test
	void ca13_33_o_autorizado_de_um_numero_de_atendimento_nao_vale_no_numero_de_comandos() {
		config(numB, "comandos_autorizados_json", "[\"5500000000055\"]");
		diz("5500000000055" + SUFIXO, "CMD-Y1", "adiciona na lista: teste 07");
		aquietarAtendimento();
		nadaNoBancoDeComandos();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_fromme_em_qualquer_forma_nunca_vira_comando / test_qa27_fromme_com_audio_nao_baixa
	@Test
	void ca13_33_o_from_me_nunca_vira_comando_nem_o_audio_e_baixado() {
		postar("atend-a", msg(B_JID, "CMD-F1").deMim().texto("adiciona na lista: teste 08").push("Eu"));
		postar("atend-a", msg(B_JID, "CMD-F2").deMim().audio(5));
		aquietarAtendimento();
		nadaNoBancoDeComandos();
		assertThat(evo.chamadas("getbase64frommediamessage")).isEmpty();
	}

	@Test
	void ca13_33_sem_key_id_grava_o_warning() {
		postar("atend-a", msg(B_JID, "SEM-ID").chave("id", null).texto("adiciona na lista: teste 09"));
		aquietarAtendimento();
		nadaNoBancoDeComandos();
		assertThat(log.tem("WARNING", "Mensagem sem key.id no número de comandos (instância atend-a): ignorada")).as(log.tudo()).isTrue();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_envio_em_curso_de_outro_numero_para_o_de_comandos_e_ignorado / test_spec27_comandos.py::test_ca27_14_fromme_e_envio_de_outro_numero
	@Test
	void ca13_33_o_envio_de_outro_numero_do_bot_com_o_mesmo_id_e_ignorado_com_o_info() {
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, 'CMD-E1', '2026-10-01T00:00:00')")
			.params(numB).update();
		diz(B_JID, "CMD-E1", "adiciona na lista: teste 10");
		aquietarAtendimento();
		nadaNoBancoDeComandos();
		assertThat(log.tem("INFO", "Mensagem CMD-E1 enviada por outro número do bot ao número de comandos (instância atend-a): ignorada")).isTrue();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_nono_digito_nos_dois_sentidos_dos_autorizados / test_nono_digito_empresa.py::test_nono_autorizados_comparam_por_formas_independente_da_normalizacao
	@Test
	void ca13_33_o_autorizado_vale_com_e_sem_o_nono_digito() throws Exception {
		config(numA, "comandos_autorizados_json", "[\"5542999990011\"]");
		String id = enviarComando("554299990011" + SUFIXO, "CMD-N1", "adiciona na lista: teste 11");
		enviarRetorno(id, Map.of("mensagens", List.of("ok")));
		esperarConcluido("CMD-N1");
		assertThat(linhaDoComando("CMD-N1").get("origem")).isEqualTo("autorizado");
		assertThat(gwFalso.envelopes().getFirst().get("numeroRemetente")).as("telefone_para_empresa devolve o nono dígito").isEqualTo("5542999990011");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_autorizados_json_corrompido_no_banco_nao_quebra
	@Test
	void ca13_33_o_autorizado_com_json_corrompido_no_banco_nao_quebra() {
		jdbc.sql("UPDATE atendimento_config SET comandos_autorizados_json = '{nao e json' WHERE numero_id = ?").param(numA).update();
		diz(AUTORIZADO_JID, "CMD-J1", "adiciona na lista: teste 12");
		aquietarAtendimento();
		nadaNoBancoDeComandos();
	}

	// port: test_spec27_comandos.py::test_ca27_10_sem_telefone_do_numero_de_comandos
	@Test
	void ca13_33_o_numero_de_comandos_sem_telefone_pergunta_a_evolution_e_grava() throws Exception {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(numA).update();
		String id = enviarComando(B_JID, "CMD-T1", "adiciona na lista: teste 13");
		assertThat(gwFalso.envelopes().getFirst().get("numeroComandos")).isEqualTo(A_TEL);
		assertThat(jdbc.sql("SELECT telefone FROM numero WHERE id = ?").param(numA).query(String.class).single()).isEqualTo(A_TEL);
		enviarRetorno(id, Map.of());
		esperarConcluido("CMD-T1");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_numero_que_deixou_de_ser_comandos_vira_corporativo
	@Test
	void ca13_33_o_numero_que_deixou_de_ser_de_comandos_vira_corporativo() {
		config(numA, "papel", "atendimento");
		assertThat(comandosDoColaborador.origemDoRemetente(A_TEL)).isEqualTo("corporativo");
		assertThat(comandosDoColaborador.origemDoRemetente("5500000000099")).isNull();
		assertThat(comandosDoColaborador.origemDoRemetente(null)).isNull();
		assertThat(comandosDoColaborador.origemDoRemetente("lixo")).isNull();
	}

	// --- CA13.34 respostas fixas ---

	// port: test_spec27_comandos.py::test_ca27_7_midia / test_ca27_6_audio_vazio / test_ca27_7_longa
	@Test
	void ca13_34_imagem_audio_sem_transcricao_e_texto_longo_respondem_o_texto_fixo_sem_chamar_o_gateway() {
		postar("atend-a", msg(B_JID, "CMD-I1").imagem("legenda", "image/jpeg"));
		esperarConcluido("CMD-I1");
		diz(B_JID, "CMD-L1", "x".repeat(4001));
		esperarConcluido("CMD-L1");
		evo.midia("bytes-do-audio".getBytes());
		PonteDasFalsas.transcritorDevolver("   ");
		postar("atend-a", msg(B_JID, "CMD-A1").audio(5));
		esperarConcluido("CMD-A1");
		assertThat(linhaDoComando("CMD-I1").get("desfecho")).isEqualTo("so_texto_audio");
		assertThat(linhaDoComando("CMD-L1").get("desfecho")).isEqualTo("longa");
		assertThat(linhaDoComando("CMD-A1").get("desfecho")).isEqualTo("audio_vazio");
		assertThat(respostas()).containsExactlyInAnyOrder(ComandosDoColaborador.SO_TEXTO_AUDIO, ComandosDoColaborador.LONGA,
				ComandosDoColaborador.AUDIO_VAZIO);
		assertThat(gwFalso.integracoes()).isEmpty();
		assertThat(linhaDoComando("CMD-I1").get("resposta")).isEqualTo("enviada");
	}

	// port: test_spec27_comandos.py::test_ca27_6_audio
	@Test
	void ca13_34_o_audio_transcrito_vai_como_texto_com_tipo_audio() throws Exception {
		evo.midia("bytes-do-audio".getBytes());
		PonteDasFalsas.transcritorDevolver("  adiciona na lista: teste 14  ");
		int antes = gwFalso.integracoes().size();
		postar("atend-a", msg(B_JID, "CMD-A2").audio(5));
		esperarAte(() -> gwFalso.integracoes().size() > antes, 30);
		var e = gwFalso.integracoes().get(antes).envelope();
		assertThat(e.get("tipo")).isEqualTo("audio");
		assertThat(e.get("mensagem")).isEqualTo("adiciona na lista: teste 14");
		esperarRecibo(String.valueOf(e.get("idPedido")));
		enviarRetorno(String.valueOf(e.get("idPedido")), Map.of());
		esperarConcluido("CMD-A2");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_texto_vazio_ou_so_espacos_nao_vira_comando / test_qa27_payload_malformado_no_numero_de_comandos
	@Test
	void ca13_34_texto_vazio_e_payload_malformado_nao_viram_comando() {
		diz(B_JID, "CMD-V1", "   ");
		postarJson("atend-a", "{\"event\":\"messages.upsert\",\"data\":{\"key\":{\"remoteJid\":\"" + B_JID + "\",\"fromMe\":false,\"id\":\"CMD-V2\"}}}");
		aquietarAtendimento();
		nadaNoBancoDeComandos();
	}

	// --- CA13.35 limite por hora ---

	// port: test_spec27_comandos.py::test_ca27_17_limite_por_hora / test_qa_spec27_ataques.py::test_qa27_limite_exato_30_passam_31_avisa_e_janela_desliza
	@Test
	void ca13_35_trinta_passam_o_31_responde_limite_uma_vez_e_os_seguintes_ficam_ignorados() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		for (int i = 1; i <= 33; i++) {
			diz(B_JID, "LIM-" + i, "adiciona na lista: teste " + i);
		}
		esperarConcluido("LIM-33");
		esperarAte(() -> contar("atendimento_comando", "concluido_em IS NULL") == 0, 60);
		assertThat(contar("atendimento_comando", "desfecho = 'nao_liberado'")).isEqualTo(30);
		assertThat(contar("atendimento_comando", "desfecho = 'limite'")).isEqualTo(1);
		assertThat(contar("atendimento_comando", "desfecho = 'limite_ignorado' AND resposta = 'nenhuma'")).isEqualTo(2);
		assertThat(respostas().stream().filter(ComandosDoColaborador.LIMITE::equals)).hasSize(1);
		assertThat(gwFalso.integracoes()).hasSize(30);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_limite_com_33_em_paralelo_do_mesmo_remetente
	@Test
	void ca13_35_trinta_e_tres_em_paralelo_do_mesmo_remetente_dao_o_mesmo_resultado() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 1; i <= 33; i++) {
			int n = i;
			tarefas.add(() -> {
				diz(B_JID, "PAR-" + n, "adiciona na lista: teste " + n);
				return null;
			});
		}
		emParalelo(tarefas);
		esperarAte(() -> contar("atendimento_comando", "") == 33 && contar("atendimento_comando", "concluido_em IS NULL") == 0, 90);
		assertThat(contar("atendimento_comando", "desfecho = 'nao_liberado'")).isEqualTo(30);
		assertThat(contar("atendimento_comando", "desfecho = 'limite'")).isEqualTo(1);
		assertThat(contar("atendimento_comando", "desfecho = 'limite_ignorado'")).isEqualTo(2);
	}

	// --- CA13.36 envelope ---

	// port: test_qa_spec27_ataques.py::test_qa27_unicode_vai_intacto_ao_gateway / test_nono_digito_empresa.py::test_nono_comando_numero
	@Test
	void ca13_36_o_envelope_vai_cifrado_na_ordem_e_o_log_do_comando_nao_tem_telefone_nome_nem_texto() throws Exception {
		String id = enviarComando(B_JID, "CMD-E2", "adiciona na lista: teste 15 ção 日本");
		var e = gwFalso.envelopes().getFirst();
		assertThat(e.keySet()).containsExactly("versao", "acao", "idPedido", "numeroRemetente", "numeroComandos", "nome", "mensagem", "tipo",
				"enviadaEm", "fuso");
		assertThat(e.get("acao")).isEqualTo("RECEBER_COMANDO_COLABORADOR");
		assertThat(e.get("versao")).isEqualTo(2);
		assertThat(e.get("nome")).isEqualTo("Colaborador Teste");
		assertThat(e.get("mensagem")).isEqualTo("adiciona na lista: teste 15 ção 日本");
		assertThat(e.get("tipo")).isEqualTo("texto");
		enviarRetorno(id, Map.of());
		esperarConcluido("CMD-E2");
		assertThat(log.tudo()).doesNotContain(B_TEL).doesNotContain("Colaborador Teste").doesNotContain("teste 15");
		assertThat(log.tem("INFO", "Gateway da empresa")).isTrue();
	}

	// --- CA13.37 desfechos ---

	private void desfecho(String waMsgId, Map<String, Object> retorno, String esperado, String... respostasEsperadas) throws Exception {
		String id = enviarComando(B_JID, waMsgId, "adiciona na lista: " + waMsgId);
		enviarRetorno(id, retorno);
		esperarConcluido(waMsgId);
		var c = linhaDoComando(waMsgId);
		assertThat(c.get("desfecho")).as(waMsgId).isEqualTo(esperado);
		assertThat(c.get("gateway_mensagem_id")).isNotNull();
		assertThat(c.get("gateway_status")).isEqualTo("ENVIADA_IA");
		assertThat(c.get("aceito_em")).isNotNull();
		assertThat(c.get("retorno_em")).isNotNull();
		assertThat(respostas()).containsExactly(respostasEsperadas);
		assertThat(c.get("resposta")).isEqualTo(respostasEsperadas.length == 0 ? "nenhuma" : "enviada");
	}

	// port: test_spec27_comandos.py::test_ca27_9_10_desfechos_do_retorno
	@Test
	void ca13_37_responder_envia_as_mensagens_em_sequencia() throws Exception {
		desfecho("DES-1", Map.of("mensagens", List.of("Primeira.", "Segunda.")), "responder", "Primeira.", "Segunda.");
	}

	// port: test_spec27_comandos.py::test_ca27_9_10_desfechos_do_retorno
	@Test
	void ca13_37_transferir_envia_so_a_mensagem_cliente_valida() throws Exception {
		desfecho("DES-2", Map.of("acao", "transferir", "mensagens", GatewayFalso.APAGAR, "motivo", "x", "mensagemCliente", "Vou passar para uma pessoa."),
				"transferir", "Vou passar para uma pessoa.");
	}

	// port: test_spec27_comandos.py::test_ca27_9_10_desfechos_do_retorno
	@Test
	void ca13_37_nao_responder_nao_envia_nada() throws Exception {
		desfecho("DES-3", Map.of("acao", "nao_responder", "mensagens", GatewayFalso.APAGAR, "motivo", "nada a fazer"), "nao_responder");
	}

	// port: test_spec27_comandos.py::test_ca27_10_erros_de_envio
	@Test
	void ca13_37_falha_ia_no_retorno_responde_falha() throws Exception {
		String id = enviarComando(B_JID, "DES-4", "adiciona na lista: DES-4");
		enviarRetorno(id, Map.of("status", "FALHA_IA", "acao", GatewayFalso.APAGAR, "mensagens", GatewayFalso.APAGAR, "motivo", "falhou"));
		esperarConcluido("DES-4");
		assertThat(linhaDoComando("DES-4").get("desfecho")).isEqualTo("falha");
		assertThat(linhaDoComando("DES-4").get("erro")).isEqualTo("falha_ia");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA);
	}

	// port: test_spec27_comandos.py::test_ca27_10_11_recibos / test_qa_spec27_ataques.py::test_qa27_gateway_fora_do_ar
	@Test
	void ca13_37_nao_associado_responde_nao_liberado_e_o_gateway_fora_do_ar_responde_falha() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		diz(B_JID, "DES-5", "adiciona na lista: DES-5");
		esperarConcluido("DES-5");
		assertThat(linhaDoComando("DES-5").get("desfecho")).isEqualTo("nao_liberado");
		assertThat(linhaDoComando("DES-5").get("gateway_status")).isEqualTo("NAO_ASSOCIADO");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.NAO_LIBERADO);
		gwFalso.parar();
		diz(B_JID, "DES-6", "adiciona na lista: DES-6");
		esperarConcluido("DES-6");
		assertThat(linhaDoComando("DES-6").get("desfecho")).isEqualTo("falha");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.NAO_LIBERADO, ComandosDoColaborador.FALHA);
	}

	// port: test_spec27_comandos.py::test_ca27_10_sem_retorno_no_prazo / test_qa_spec27_ataques.py::test_qa27_callback_depois_do_prazo_nao_gera_segunda_resposta
	@Test
	void ca13_37_sem_retorno_no_prazo_responde_falha_e_o_callback_depois_do_prazo_nao_gera_segunda_resposta() throws Exception {
		String id = enviarComando(B_JID, "DES-7", "adiciona na lista: DES-7");
		esperarConcluido("DES-7");
		assertThat(linhaDoComando("DES-7").get("erro")).isEqualTo("sem_retorno");
		assertThat(linhaDoComando("DES-7").get("desfecho")).isEqualTo("falha");
		enviarRetorno(id, Map.of("mensagens", List.of("tarde demais")));
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA);
		assertThat(esperas.descartes()).extracting(d -> d.get("motivo")).isNotEmpty();
	}

	// --- CA13.38 idempotência ---

	// port: test_qa_spec27_ataques.py::test_qa27_cinco_webhooks_iguais_em_paralelo_e_cinco_callbacks_em_paralelo / test_spec27_comandos.py::test_ca27_12_webhook_duplicado_em_paralelo
	@Test
	void ca13_38_o_mesmo_key_id_em_5_webhooks_e_5_callbacks_paralelos_da_um_comando_um_pedido_e_uma_resposta() throws Exception {
		List<Callable<Object>> webhooks = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			webhooks.add(() -> {
				diz(B_JID, "IDEM-1", "adiciona na lista: idem");
				return null;
			});
		}
		emParalelo(webhooks);
		esperarAte(() -> gwFalso.integracoes().size() >= 1, 30);
		aquietarAtendimento();
		assertThat(contar("atendimento_comando", "wa_msg_id = 'IDEM-1'")).isEqualTo(1);
		assertThat(gwFalso.integracoes()).hasSize(1);
		String id = String.valueOf(gwFalso.integracoes().getFirst().envelope().get("idPedido"));
		esperarRecibo(id);
		List<Callable<Integer>> callbacks = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			callbacks.add(() -> {
				retorno(GatewayFalso.corpoDoRetorno(id, Map.of("mensagens", List.of("uma só"))));
				return 1;
			});
		}
		emParalelo(callbacks);
		esperarConcluido("IDEM-1");
		assertThat(respostas()).containsExactly("uma só");
		assertThat(gwFalso.integracoes()).hasSize(1);
	}

	// port: test_spec27_comandos.py::test_ca27_12_on_conflict_sem_a_dedupe_do_webhook
	@Test
	void ca13_38_o_on_conflict_segura_mesmo_sem_a_dedupe_do_webhook_e_a_resposta_reservada_nao_sai_duas_vezes() {
		var numero = repositorioDeNumeros.achar(numA).orElseThrow();
		var entrada = new br.com.confirmia.assistente.webhook.Entrada(B_JID, "individual", B_JID, "Colaborador Teste", "texto", "adiciona na lista: dup",
				"DUP-1", null, null, null, false);
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		comandosDoColaborador.comandoDoColaborador(numero, B_JID, entrada, "conversation");
		comandosDoColaborador.comandoDoColaborador(numero, B_JID, entrada, "conversation");
		assertThat(contar("atendimento_comando", "wa_msg_id = 'DUP-1'")).isEqualTo(1);
		assertThat(log.tem("INFO", "Atendimento: comando repetido na instância atend-a: ignorado")).isTrue();
		esperarConcluido("DUP-1");
		var linha = linhaDoComando("DUP-1");
		comandosDoColaborador.responder(linha, List.of("de novo"));
		assertThat(respostas()).containsExactly(ComandosDoColaborador.NAO_LIBERADO);
		assertThat(log.tem("INFO", "já tinha resposta: nada enviado de novo")).isTrue();
	}

	// --- CA13.39 isolamento ---

	// port: test_spec27_comandos.py::test_ca27_13_destino_divergente / test_qa_spec27_ataques.py::test_qa27_retorno_de_comando_com_outra_chave_ou_token_nao_vale
	@Test
	void ca13_39_o_retorno_de_comando_com_destino_divergente_nao_vale() throws Exception {
		String id = enviarComando(B_JID, "ISO-1", "adiciona na lista: iso");
		retorno(GatewayFalso.corpoDoRetorno(id, Map.of("numeroRemetente", "5500000000099")));
		retorno(GatewayFalso.corpoDoRetorno(id, Map.of("conversaId", "c-1")));
		retorno(GatewayFalso.corpoDoRetorno(id, Map.of("numeroComandos", "5500000000098")));
		assertThat(respostas()).isEmpty();
		assertThat(linhaDoComando("ISO-1").get("concluido_em")).isNull();
		assertThat(esperas.descartes()).hasSize(3);
		enviarRetorno(id, Map.of("numeroRemetente", B_TEL, "numeroComandos", A_TEL, "mensagens", List.of("valeu")));
		esperarConcluido("ISO-1");
		assertThat(respostas()).containsExactly("valeu");
	}

	// port: test_spec27_comandos.py::test_ca27_13_cruzados_com_pedido_de_cliente / test_qa_spec27_ataques.py::test_qa27_retornos_trocados_entre_comando_e_pedido_de_cliente
	@Test
	void ca13_39_o_retorno_de_pedido_de_cliente_com_dado_de_comando_e_recusado() throws Exception {
		long conversa = conversaDoPedido();
		var pedido = PedidosDaEmpresa.pedidoV1();
		var futuro = iniciar(pedido, conversa);
		String id = esperarIntegracoes(1);
		esperarRecibo(id);
		retorno(GatewayFalso.corpoDoRetorno(id, Map.of("numeroComandos", A_TEL)));
		assertThat(futuro.isDone()).isFalse();
		enviarRetorno(id, Map.of());
		assertThat(esperarResultado(futuro).acao()).isEqualTo("responder");
	}

	// port: test_qa_spec27_ataques.py::test_qa27_troca_do_numero_de_comandos_com_comando_em_espera
	@Test
	void ca13_39_a_troca_do_numero_de_comandos_com_um_comando_em_espera_responde_pelo_numero_e_jid_gravados() throws Exception {
		String id = enviarComando(B_JID, "TROCA-1", "adiciona na lista: troca");
		config(numA, "papel", "atendimento");
		config(numB, "papel", "comandos");
		enviarRetorno(id, Map.of("mensagens", List.of("pelo número gravado")));
		esperarConcluido("TROCA-1");
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().instancia()).isEqualTo("atend-a");
		assertThat(envios().getFirst().number()).contains(B_TEL);
	}

	// --- CA13.40 espera, lock e concorrência ---

	// port: test_spec27_comandos.py::test_ca27_19_espera_sem_lock_e_no_maximo_20 / test_ca27_8_envio_sob_o_lock
	@Test
	void ca13_40_a_espera_pelo_gateway_nao_segura_o_lock_e_o_envio_da_resposta_grava_mensagem_enviada() throws Exception {
		String id = enviarComando(B_JID, "LCK-1", "adiciona na lista: lock");
		assertThat(locks.ocupado(numA, B_JID)).as("esperando o retorno, sem lock").isFalse();
		enviarRetorno(id, Map.of("mensagens", List.of("com lock só no envio")));
		esperarConcluido("LCK-1");
		assertThat(enviadasRegistradas(numA)).hasSize(1);
		assertThat(locks.ocupado(numA, B_JID)).isFalse();
	}

	// port: test_qa_spec27_ataques.py::test_qa27_25_remetentes_em_paralelo_no_maximo_20_esperando
	@Test
	void ca13_40_no_maximo_20_esperas_ao_mesmo_tempo_com_25_remetentes() throws Exception {
		List<String> telefones = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			telefones.add("55000000" + String.format("%05d", 40000 + i));
		}
		config(numA, "comandos_autorizados_json", "[" + String.join(",", telefones.stream().map(t -> "\"" + t + "\"").toList()) + "]");
		for (int i = 0; i < 25; i++) {
			diz(telefones.get(i) + SUFIXO, "MAX-" + i, "adiciona na lista: max " + i);
		}
		esperarAte(() -> gwFalso.integracoes().size() >= 20, 60);
		aquietarAtendimento();
		assertThat(gwFalso.integracoes()).as("a vaga 21 espera o semáforo").hasSize(20);
		assertThat(comandosDoColaborador.emEspera()).isEqualTo(25);
		for (int rodada = 0; rodada < 3; rodada++) {
			for (var i : new ArrayList<>(gwFalso.integracoes())) {
				String id = String.valueOf(i.envelope().get("idPedido"));
				if (esperas.mensagemIdDe(id) != null) {
					retorno(GatewayFalso.corpoDoRetorno(id, Map.of("mensagens", List.of("ok"))));
				}
			}
			dormir(400);
		}
		esperarAte(() -> contar("atendimento_comando", "concluido_em IS NULL") == 0, 60);
		assertThat(gwFalso.integracoes()).hasSize(25);
		assertThat(gwFalso.maximoSimultaneo()).isLessThanOrEqualTo(20);
	}

	// port: test_qa_spec27_ataques.py::test_qa27_numero_de_comandos_excluido_durante_a_espera
	@Test
	void ca13_40_o_numero_excluido_durante_a_espera_nao_envia_nada() throws Exception {
		String id = enviarComando(B_JID, "DEL-1", "adiciona na lista: del");
		jdbc.sql("DELETE FROM numero WHERE id = ?").param(numA).update();
		enviarRetorno(id, Map.of("mensagens", List.of("para ninguém")));
		dormir(500);
		assertThat(envios()).isEmpty();
	}

	// --- CA13.41 subida e desligamento ---

	// port: test_spec27_comandos.py::test_ca27_18_recuperar / test_qa_spec27_ataques.py::test_qa27_queda_logo_depois_do_insert_e_fronteira_dos_60_min
	@Test
	void ca13_41_na_subida_os_abertos_viram_interrompido_e_so_os_criados_ha_menos_de_60_min_recebem_falha() {
		semearComandoAberto("REC-10M", 600);
		semearComandoAberto("REC-60M", 3600);
		semearComandoAberto("REC-2H", 7200);
		comandosDoColaborador.recuperar();
		for (String id : List.of("REC-10M", "REC-60M", "REC-2H")) {
			assertThat(linhaDoComando(id).get("desfecho")).as(id).isEqualTo("interrompido");
			assertThat(linhaDoComando(id).get("concluido_em")).isNotNull();
		}
		assertThat(linhaDoComando("REC-10M").get("resposta")).isEqualTo("enviada");
		assertThat(linhaDoComando("REC-60M").get("resposta")).as(">= 60 min").isEqualTo("enviada");
		assertThat(linhaDoComando("REC-2H").get("resposta")).isEqualTo("nenhuma");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA, ComandosDoColaborador.FALHA);
		assertThat(gwFalso.integracoes()).as("nunca reenviados ao gateway").isEmpty();
		assertThat(log.tem("WARNING", "Atendimento: 3 comando(s) interrompido(s) na última execução: não serão reenviados ao gateway")).as(log.tudo()).isTrue();
	}

	// port: test_spec27_comandos.py::test_ca27_18_encerrar_cancela_e_a_subida_conclui
	@Test
	void ca13_41_o_desligamento_cancela_as_esperas_e_a_subida_seguinte_as_conclui_sem_reenviar() throws Exception {
		String id = enviarComando(B_JID, "DESL-1", "adiciona na lista: desl");
		comandosDoColaborador.encerrar();
		assertThat(comandosDoColaborador.emEspera()).isZero();
		assertThat(linhaDoComando("DESL-1").get("concluido_em")).as("fica em aberto").isNull();
		comandosDoColaborador.recuperar();
		assertThat(linhaDoComando("DESL-1").get("desfecho")).isEqualTo("interrompido");
		assertThat(respostas()).containsExactly(ComandosDoColaborador.FALHA);
		assertThat(gwFalso.integracoes()).hasSize(1);
		assertThat(id).isNotNull();
	}

	// --- CA13.42 segredos ---

	// port: test_spec27_comandos.py::test_ca27_20_varredura / test_qa_spec27_ataques.py::test_qa27_segredos_fora_de_log_banco_api_e_mensagem
	@Test
	void ca13_42_nenhum_segredo_nem_o_texto_do_comando_chega_ao_log_ao_banco_ou_a_mensagem_ao_colaborador() throws Exception {
		String id = enviarComando(B_JID, "SEG-1", "adiciona na lista: texto-do-comando-secreto");
		enviarRetorno(id, Map.of("mensagens", List.of("feito")));
		esperarConcluido("SEG-1");
		String tudo = tudoDoBanco() + log.tudo() + respostas();
		for (String segredo : List.of(GatewayFalso.CLIENT_ID, GatewayFalso.CLIENT_SECRET, GatewayFalso.CHAVE_B64, GatewayFalso.RETORNO_TOKEN,
				GatewayFalso.PREFIXO_BEARER)) {
			assertThat(tudo).as(segredo).doesNotContain(segredo);
		}
		assertThat(log.tudo()).doesNotContain("texto-do-comando-secreto");
		assertThat(tudoDoBanco()).doesNotContain("texto-do-comando-secreto");
	}

	private void semearComandoAberto(String waMsgId, int segundosAtras) {
		jdbc.sql("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) "
				+ "VALUES (?, ?, ?, ?, 'corporativo', 'texto', ?, ?)")
			.params(numA, waMsgId, B_JID, B_TEL, java.util.UUID.randomUUID().toString(), agoraMais(-segundosAtras)).update();
	}

	@Autowired
	br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros repositorioDeNumeros;
}
