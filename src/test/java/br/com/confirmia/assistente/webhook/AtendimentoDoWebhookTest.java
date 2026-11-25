package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CA03.12: no ATENDIMENTO (instância {@code atend-teste}), depois do dedupe e do jid a mensagem vai para o
 * ProcessadorDoAtendimento (roteamento.py:372-380), e o caminho do PESSOAL (pendente, lock, tratador) não roda.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class AtendimentoDoWebhookTest extends BaseDeEventos {

	@Autowired
	private LocksDeConversa locks;

	@Test
	void ca03_12_o_contexto_e_de_atendimento() {
		assertThat(atendimento()).isTrue();
		assertThat(principal()).isEqualTo("atend-teste");
	}

	@Test
	void ca03_12_mensagem_vai_ao_processador_com_os_campos_certos() {
		var evento = upsert("atend-teste", JID_A, "AT1");
		postar("atend-teste", evento);
		esperarEntregas(1);
		esperarQuieto();
		assertThat(atendimento.chamadas()).isEqualTo(1);
		var m = atendimento.recebidas().getFirst();
		assertThat(m.numeroId()).isEqualTo(idDoPrincipal);
		assertThat(m.instancia()).isEqualTo("atend-teste");
		assertThat(m.conversaId()).isNull();
		assertThat(m.jid()).isEqualTo(JID_A);
		assertThat(m.autor()).isEqualTo(JID_A);
		assertThat(m.waMsgId()).isEqualTo("AT1");
		assertThat(m.deMim()).isFalse();
		assertThat(m.data()).isEqualTo(json(JSON.writeValueAsString(evento.get("data"))));
		assertThat(m.data().path("key").path("id").asString()).isEqualTo("AT1");
		assertThat(m.data().path("pushName").asString()).isEqualTo("Fulano");
	}

	@Test
	void ca03_12_o_caminho_do_pessoal_nao_roda_sem_pendente_sem_tratador_sem_lock() {
		postar("atend-teste", upsert("atend-teste", JID_A, "AT2"));
		esperarEntregas(1);
		esperarQuieto();
		assertThat(tratador.chamadas()).isZero();
		assertThat(contarConversas()).as("nenhuma conversa pendente").isZero();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_12_from_me_vai_ao_processador_com_de_mim_verdadeiro() {
		postar("atend-teste", upsert("atend-teste", JID_A, "AT3", true));
		esperarEntregas(1);
		var m = atendimento.recebidas().getFirst();
		assertThat(m.deMim()).isTrue();
		assertThat(m.jid()).isEqualTo(JID_A);
		assertThat(contarConversas()).isZero();
		assertThat(tratador.chamadas()).isZero();
	}

	@Test
	void ca03_12_a_classificacao_de_eco_e_de_outro_numero_e_do_modulo_nao_do_receptor() {
		// roteamento.py:374-376: no ATENDIMENTO o receptor não olha mensagem_enviada; o módulo classifica sob o lock
		long b = semearNumero("atend-b");
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, 'ECO1', '2026-10-12T09:59:00')")
				.params(b).update();
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, 'ECO2', '2026-10-12T09:59:00')")
				.params(idDoPrincipal).update();
		postar("atend-teste", upsert("atend-teste", JID_A, "ECO1"));
		postar("atend-teste", upsert("atend-teste", JID_A, "ECO2", true));
		esperarEntregas(2);
		assertThat(atendimento.recebidas()).extracting(MensagemRecebida::waMsgId).containsExactlyInAnyOrder("ECO1", "ECO2");
	}

	@Test
	void ca03_12_lid_e_resolvido_para_o_jid_do_telefone_antes_do_processador() {
		String corpo = "{\"event\":\"messages.upsert\",\"instance\":\"atend-teste\",\"data\":{\"key\":{\"remoteJid\":\"" + LID_A
				+ "\",\"remoteJidAlt\":\"" + JID_B + "\",\"fromMe\":false,\"id\":\"AT4\"},\"message\":{\"conversation\":\"oi\"},"
				+ "\"messageType\":\"conversation\"}}";
		postar("atend-teste", corpo);
		esperarEntregas(1);
		assertThat(atendimento.recebidas().getFirst().jid()).isEqualTo(JID_B);
	}

	@ParameterizedTest
	@ValueSource(strings = {"status@broadcast", "123@newsletter", "@s.whatsapp.net", "lixo", "5500000000011@S.WHATSAPP.NET",
			"100000000000001@lid"})
	void ca03_12_jid_invalido_para_antes_do_processador_mas_o_dedupe_ja_gravou(String jid) {
		postar("atend-teste", upsert("atend-teste", jid, "AT5"));
		Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> eventosGravados(idDoPrincipal, "AT5") == 1);
		esperarQuieto();
		assertThat(atendimento.chamadas()).isZero();
	}

	@Test
	void ca03_12_repetido_vai_uma_vez_so_ao_processador_e_grava_uma_linha() {
		var evento = upsert("atend-teste", JID_A, "AT6");
		postar("atend-teste", evento);
		postar("atend-teste", evento);
		esperarEntregas(1);
		esperarQuieto();
		assertThat(atendimento.chamadas()).isEqualTo(1);
		assertThat(eventosGravados(idDoPrincipal, "AT6")).isEqualTo(1);
	}

	@RepeatedTest(3)
	void ca03_12_vinte_simultaneos_do_mesmo_evento_dao_uma_entrega_ao_processador() throws Exception {
		var evento = upsert("atend-teste", JID_A, "AT7");
		List<Supplier<MvcResult>> tarefas = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> postar("atend-teste", evento));
		}
		emParalelo(tarefas);
		esperarEntregas(1);
		esperarQuieto();
		assertThat(atendimento.chamadas()).isEqualTo(1);
		assertThat(eventosGravados(idDoPrincipal, "AT7")).isEqualTo(1);
	}

	@Test
	void ca03_12_sem_key_id_segue_sem_dedupe_e_wa_msg_id_nulo() {
		postar("atend-teste", upsert("atend-teste", JID_A, null));
		postar("atend-teste", upsert("atend-teste", JID_A, null));
		esperarEntregas(2);
		esperarQuieto();
		assertThat(atendimento.chamadas()).isEqualTo(2);
		assertThat(atendimento.recebidas()).allSatisfy(m -> assertThat(m.waMsgId()).isNull());
		assertThat(eventosGravados()).isZero();
	}

	@Test
	void ca03_12_o_mesmo_key_id_em_dois_numeros_do_atendimento_conta_duas_vezes() {
		long b = semearNumero("atend-b");
		postar("atend-teste", upsert("atend-teste", JID_A, "AT8"));
		postar("atend-b", upsert("atend-b", JID_A, "AT8"));
		esperarEntregas(2);
		esperarQuieto();
		assertThat(atendimento.recebidas()).extracting(MensagemRecebida::numeroId)
				.containsExactlyInAnyOrder(idDoPrincipal, b);
		assertThat(eventosGravados()).isEqualTo(2);
	}

	@Test
	void ca03_12_connection_update_no_atendimento_grava_o_status_e_nao_chama_o_processador() {
		postar("atend-teste", connectionUpdate("atend-teste", java.util.Map.of("state", "open")));
		Awaitility.await().pollInSameThread().atMost(PRAZO).untilAsserted(() -> assertThat(linha(idDoPrincipal)).containsEntry("status", "conectado"));
		esperarQuieto();
		assertThat(atendimento.chamadas()).isZero();
	}

	@Test
	void ca03_12_eventos_que_nao_sao_mensagem_nao_chegam_ao_processador() {
		postar("atend-teste", "{\"event\":\"qrcode.updated\",\"instance\":\"atend-teste\",\"data\":{\"qrcode\":{}}}");
		postar("atend-teste", "{\"event\":\"presence.update\",\"instance\":\"atend-teste\",\"data\":{}}");
		postar("atend-teste", "{\"event\":\"\",\"instance\":\"atend-teste\",\"data\":{}}");
		esperarQuieto();
		assertThat(atendimento.chamadas()).isZero();
		assertThat(eventosGravados()).isZero();
	}
}
