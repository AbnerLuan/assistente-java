package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** CA03.6: dedupe pelo key.id (db.registrar_evento, db.py:709-716), no PESSOAL; o ATENDIMENTO está em AtendimentoDoWebhookTest. */
@ExtendWith(OutputCaptureExtension.class)
class DedupeDoWebhookTest extends BaseDeEventos {

	@Test
	void ca03_6_o_mesmo_key_id_no_mesmo_numero_e_tratado_uma_vez() {
		semearConversa(idDoPrincipal, JID_A);
		var evento = upsert(principal(), JID_A, "DUP1");
		postar(evento);
		postar(evento);
		esperarEntregas(1);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(1);
		assertThat(eventosGravados(idDoPrincipal, "DUP1")).isEqualTo(1);
		assertThat(eventosGravados()).isEqualTo(1);
		var m = tratador.recebidas().getFirst();
		assertThat(m.waMsgId()).isEqualTo("DUP1");
		assertThat(m.numeroId()).isEqualTo(idDoPrincipal);
		// port: test_ca02_3_dedupe_mesmo_payload
	}

	@Test
	void ca03_6_a_linha_gravada_traz_numero_id_wa_msg_id_e_recebido_em() {
		semearConversa(idDoPrincipal, JID_A);
		postar(upsert(principal(), JID_A, "LINHA1"));
		esperarEntregas(1);
		var linha = jdbc.sql("SELECT * FROM webhook_evento WHERE wa_msg_id = 'LINHA1'").query().singleRow();
		assertThat(((Number) linha.get("numero_id")).longValue()).isEqualTo(idDoPrincipal);
		assertThat(linha.get("recebido_em")).isNotNull();
		assertThat(String.valueOf(linha.get("recebido_em"))).startsWith(AGORA.substring(0, 10));
	}

	@RepeatedTest(3)
	void ca03_6_vinte_entregas_simultaneas_do_mesmo_evento_dao_uma_linha_e_um_tratamento() throws Exception {
		semearConversa(idDoPrincipal, JID_A);
		var evento = upsert(principal(), JID_A, "SIM20");
		List<Supplier<MvcResult>> tarefas = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> postar(evento));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas).hasSize(20).allSatisfy(r -> {
			assertThat(status(r)).isEqualTo(200);
			assertThat(texto(r)).isEqualTo("{\"ok\":true}");
		});
		esperarEntregas(1);
		esperarQuieto();
		assertThat(tratador.chamadas()).as("entregas ao tratador").isEqualTo(1);
		assertThat(eventosGravados(idDoPrincipal, "SIM20")).as("linhas em webhook_evento").isEqualTo(1);
		assertThat(eventosGravados()).isEqualTo(1);
		// port: test_dedupe_20_eventos_iguais_simultaneos
	}

	@RepeatedTest(3)
	void ca03_6_vinte_simultaneos_de_jid_novo_dao_uma_pendente_e_nenhum_tratamento() throws Exception {
		var evento = upsert(principal(), JID_C, "NOVO");
		List<Supplier<MvcResult>> tarefas = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> postar(evento));
		}
		emParalelo(tarefas);
		Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> contarConversas(idDoPrincipal, JID_C) >= 1);
		esperarQuieto();
		assertThat(contarConversas(idDoPrincipal, JID_C)).isEqualTo(1);
		assertThat(eventosGravados(idDoPrincipal, "NOVO")).isEqualTo(1);
		assertThat(tratador.chamadas()).isZero();
		// port: test_dedupe_20_simultaneos_de_jid_novo_uma_pendente
	}

	@RepeatedTest(3)
	void ca03_6_vinte_eventos_distintos_da_mesma_conversa_sao_todos_tratados() throws Exception {
		semearConversa(idDoPrincipal, JID_A);
		List<Supplier<MvcResult>> tarefas = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			var evento = upsert(principal(), JID_A, "DIST" + i);
			tarefas.add(() -> postar(evento));
		}
		emParalelo(tarefas);
		esperarEntregas(20);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(20);
		assertThat(eventosGravados()).isEqualTo(20);
		assertThat(tratador.recebidas().stream().map(MensagemRecebida::waMsgId).distinct().count()).isEqualTo(20);
	}

	@Test
	void ca03_6_o_mesmo_key_id_em_numeros_diferentes_vale_para_cada_um() {
		long b = semearNumero(inst("b"));
		semearConversa(idDoPrincipal, JID_A);
		semearConversa(b, JID_A);
		postar(principal(), upsert(principal(), JID_A, "MESMO"));
		postar(inst("b"), upsert(inst("b"), JID_A, "MESMO"));
		esperarEntregas(2);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(2);
		assertThat(tratador.recebidas()).extracting(MensagemRecebida::numeroId).containsExactlyInAnyOrder(idDoPrincipal, b);
		assertThat(eventosGravados(idDoPrincipal, "MESMO")).isEqualTo(1);
		assertThat(eventosGravados(b, "MESMO")).isEqualTo(1);
		// port: test_ca02_3_dedupe_e_por_numero
	}

	@Test
	void ca03_6_o_dedupe_vale_para_o_que_vira_pendente() {
		long b = semearNumero(inst("b"));
		for (int i = 0; i < 3; i++) {
			postar(inst("b"), upsert(inst("b"), JID_B, "P1"));
		}
		Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> contarConversas(b, JID_B) >= 1);
		esperarQuieto();
		assertThat(contarConversas(b, JID_B)).isEqualTo(1);
		assertThat(eventosGravados(b, "P1")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT autorizada FROM conversa WHERE numero_id = ? AND jid = ?").params(b, JID_B)
				.query(Integer.class).single()).isZero();
		// port: test_ca02_3_dedupe_vale_para_pendente
	}

	@Test
	void ca03_6_o_dedupe_acontece_antes_do_jid_e_grava_mesmo_quando_o_jid_e_invalido() {
		postar(upsert(principal(), "status@broadcast", "BC1"));
		Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> eventosGravados(idDoPrincipal, "BC1") == 1);
		esperarQuieto();
		assertThat(tratador.chamadas()).isZero();
		assertThat(contarConversas()).isZero();
		// roteamento.py:366-373: registrar_evento vem antes de resolver_jid
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "\"\"", "123", "[\"x\"]", "{\"a\":1}", "true", "AUSENTE"})
	void ca03_6_sem_key_id_texto_segue_sem_dedupe_e_nao_grava(String id, CapturedOutput saida) {
		semearConversa(idDoPrincipal, JID_A);
		String key = id.equals("AUSENTE") ? "" : ",\"id\":" + id;
		String corpo = "{\"event\":\"messages.upsert\",\"instance\":\"" + principal()
				+ "\",\"data\":{\"key\":{\"remoteJid\":\"" + JID_A + "\",\"fromMe\":false" + key
				+ "},\"pushName\":\"Fulano\",\"message\":{\"conversation\":\"oi\"},\"messageType\":\"conversation\"}}";
		postar(principal(), corpo);
		postar(principal(), corpo);
		esperarEntregas(2);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(2);
		assertThat(eventosGravados()).isZero();
		assertThat(tratador.recebidas()).allSatisfy(m -> assertThat(m.waMsgId()).isNull());
		assertThat(saida.getAll()).contains("sem key.id");
		// port: test_webhook_key_id_nulo_segue_sem_dedupe, test_webhook_key_sem_campo_id
	}

	@Test
	void ca03_6_key_id_com_maiusculas_ou_espacos_diferentes_sao_eventos_diferentes() {
		semearConversa(idDoPrincipal, JID_A);
		postar(upsert(principal(), JID_A, "Abc"));
		postar(upsert(principal(), JID_A, "abc"));
		postar(upsert(principal(), JID_A, "abc "));
		esperarEntregas(3);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(3);
		assertThat(eventosGravados()).isEqualTo(3);
	}

	@Test
	void ca03_6_key_id_unicode_e_longo_e_deduplicado_normalmente() {
		semearConversa(idDoPrincipal, JID_A);
		String id = "ID-ção-😀-" + "x".repeat(2000);
		postar(upsert(principal(), JID_A, id));
		postar(upsert(principal(), JID_A, id));
		esperarEntregas(1);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(1);
		assertThat(eventosGravados(idDoPrincipal, id)).isEqualTo(1);
	}

	@Test
	void ca03_6_evento_repetido_depois_de_um_intervalo_continua_repetido() {
		semearConversa(idDoPrincipal, JID_A);
		var evento = upsert(principal(), JID_A, "TARDE");
		postar(evento);
		esperarEntregas(1);
		relogio.avancar(Duration.ofHours(1));
		postar(evento);
		esperarQuieto();
		assertThat(tratador.chamadas()).isEqualTo(1);
		assertThat(eventosGravados()).isEqualTo(1);
	}
}
