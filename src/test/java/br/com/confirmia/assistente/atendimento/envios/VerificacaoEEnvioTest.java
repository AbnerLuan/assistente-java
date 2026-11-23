package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/**
 * CA16.10 (verificacao do WhatsApp e pulos) e CA16.11 (envio sob o lock, registro antes de soltar, conversa e eco). Portados de
 * test_spec26_envio_massa.py (CA26.7, CA26.8, CA26.9). A Evolution e so a EvolutionFalsa no loopback.
 */
class VerificacaoEEnvioTest extends BaseDoEnvioEmMassa {

	private void bloquear(long numeroId, String jid) {
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00')")
			.params(numeroId, jid).update();
	}

	private Map<String, Object> item(long loteId, int ordem) {
		return itens(loteId).get(ordem);
	}

	// --- CA16.10 ---

	@Test
	void ca16_10_sem_whatsapp_pulado_com_o_motivo_e_nada_e_enviado() { // port: test_ca26_8_sem_whatsapp_pulado_com_o_motivo_...
		evo.semWhatsapp(tel(1));
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		var i = item(id, 0);
		assertThat(i.get("estado")).isEqualTo("pulado");
		assertThat(i.get("motivo")).isEqualTo("sem_whatsapp");
		assertThat(i.get("conversa_id")).isNull();
		assertThat(totalDeEnvios()).isZero();
		assertThat(conversaDoPar(numA, tel(1))).isNull();
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		em(5);
		assertThat(enviados()).containsExactly(tel(2));
	}

	@Test
	void ca16_10_lista_toda_sem_whatsapp_conclui_sem_enviar_e_pulados_seguidos_nao_pausam() { // port: ..._lista_toda_..., ..._mais_de_cinco_pulados_...
		for (int n = 1; n <= 8; n++) {
			evo.semWhatsapp(tel(n));
		}
		long id = novoLote("numeros", tels(1, 8));
		for (int i = 0; i < 12; i++) {
			em(10);
		}
		assertThat(estados(id)).containsOnly("pulado").hasSize(8);
		assertThat(estadoDoLote(id)).isEqualTo("concluido");
		assertThat(totalDeEnvios()).isZero();
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
	}

	@Test
	void ca16_10_bloqueado_neste_numero_pulado_e_em_outro_numero_nao() { // port: test_ca26_8_bloqueado_no_numero_pulado_...
		bloquear(numA, jidDe(tel(1)));
		long la = novoLote("numeros", List.of(tel(1)));
		long lb = novoLote("numero_id", numB, "numeros", List.of(tel(1)));
		ciclo();
		assertThat(item(la, 0).get("estado")).isEqualTo("pulado");
		assertThat(item(la, 0).get("motivo")).isEqualTo("bloqueado");
		assertThat(estados(lb)).containsExactly("enviado");
		assertThat(instanciasDosEnvios()).containsExactly("atend-b");
	}

	@Test
	void ca16_10_conversa_silenciada_pulada_e_sem_mensagem_e_em_outro_numero_nao_pula() { // port: ..._silenciada_pulada_e_sem_mensagem, ..._silenciada_em_um_numero_...
		long c = semearConversa(numA, jidDe(tel(1)), "Cliente", "silenciada");
		long la = novoLote("numeros", List.of(tel(1)));
		long lb = novoLote("numero_id", numB, "numeros", List.of(tel(1)));
		ciclo();
		assertThat(item(la, 0).get("estado")).isEqualTo("pulado");
		assertThat(item(la, 0).get("motivo")).isEqualTo("silenciada");
		assertThat(mensagensDaConversa(c)).isEmpty();
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(estados(lb)).containsExactly("enviado");
		assertThat(instanciasDosEnvios()).containsExactly("atend-b");
	}

	private void evolutionForaNaVerificacao(String modo) {
		evo.falhar("numeros", modo);
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		assertThat(estados(id)).as(modo).containsExactly("pendente", "pendente");
		assertThat(totalDeEnvios()).isZero();
		assertThat(l(item(id, 0).get("tentativas"))).isZero();
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(60));
		assertThat(log.tem("WARNING", "Envio em massa: a verificação de telefone falhou no lote " + id + " (")).as(log.tudo()).isTrue();
		assertThat(log.tudo()).doesNotContain(tel(1)).doesNotContain(TEXTO);
		evo.curar("numeros");
		em(59);
		assertThat(totalDeEnvios()).isZero();
		em(1);
		assertThat(enviados()).containsExactly(tel(1));
	}

	@Test
	void ca16_10_evolution_500_na_verificacao_nao_consome_o_item_e_tenta_em_60_s() { // port: test_ca26_8_evolution_fora_... [RuntimeError, HTTPStatusError]
		evolutionForaNaVerificacao("500");
	}

	@Test
	void ca16_10_corpo_que_nao_e_lista_na_verificacao_nao_vira_sem_whatsapp() { // D9
		evolutionForaNaVerificacao("objeto");
	}

	@Test
	void ca16_10_html_e_conexao_derrubada_na_verificacao_nao_consomem_o_item() { // port: ..._ConnectError, ValueError (json invalido)
		evolutionForaNaVerificacao("nao_json");
	}

	@Test
	void ca16_10_conexao_derrubada_na_verificacao_nao_consome_o_item() {
		evolutionForaNaVerificacao("derrubar");
	}

	@Test
	void ca16_10_instancia_de_outro_perfil_levanta_sem_chamar_a_evolution_e_o_item_nao_e_consumido() { // D9
		jdbc.sql("UPDATE numero SET instancia = 'pessoal-x' WHERE id = ?").param(numA).update();
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(estados(id)).containsExactly("pendente");
		assertThat(evo.pedidos()).as("nada chamado").isEmpty();
		assertThat(log.tem("ERROR", "verificar telefones")).isTrue();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(60));
	}

	@Test
	void ca16_10_evolution_fora_muitas_vezes_nunca_pausa_nem_queima_o_item() { // port: test_ca26_8_evolution_fora_muitas_vezes_...
		evo.falhar("numeros", "500");
		long id = novoLote("numeros", List.of(tel(1)));
		for (int i = 0; i < 20; i++) {
			em(61);
		}
		assertThat(estados(id)).containsExactly("pendente");
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		assertThat(evo.chamadas("numeros")).hasSize(20);
		assertThat(l(item(id, 0).get("tentativas"))).isZero();
	}

	@Test
	void ca16_10_usa_o_jid_devolvido_pela_evolution_com_o_nono_digito_resolvido() { // port: test_ca26_8_usa_o_jid_devolvido_...
		String t = "5531987654321";
		evo.jidDoTelefone(t, "553187654321@s.whatsapp.net");
		long id = novoLote("numeros", List.of("31 98765-4321"));
		ciclo();
		assertThat(envios()).extracting(Enviado::number).containsExactly("553187654321@s.whatsapp.net");
		var i = item(id, 0);
		assertThat(i.get("telefone")).isEqualTo(t);
		assertThat(i.get("jid")).isEqualTo("553187654321@s.whatsapp.net");
		assertThat(conversaDoPar(numA, "553187654321")).isNotNull();
		assertThat(conversaDoPar(numA, t)).isNull();
	}

	@Test
	void ca16_10_verifica_so_o_telefone_do_item_e_pela_instancia_do_lote() { // port: test_ca26_8_verifica_so_o_telefone_do_item_...
		novoLote("numero_id", numB, "numeros", List.of(tel(5), tel(6)));
		ciclo();
		assertThat(verificacoes()).containsExactly("atend-b:" + tel(5));
		assertThat(evo.chamadas("numeros").getFirst().header("apikey")).isNotBlank();
	}

	// --- CA16.11 ---

	@Test
	void ca16_11_lock_e_trava_seguros_durante_o_sendtext_e_mensagem_enviada_antes_de_soltar() { // port: test_ca26_7_lock_e_trava_seguros_...
		var visto = new ArrayList<String>();
		var travasVistas = new ArrayList<Integer>();
		evo.antesDeResponderSendText((pedido, id) -> {
			visto.add(locks.ocupado(numA, jidDe(tel(1))) ? "lock" : "livre");
			travasVistas.add(travas.quantas());
		});
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(visto).containsExactly("lock");
		assertThat(travasVistas).containsExactly(1);
		assertThat(locks.ocupado(numA, jidDe(tel(1)))).isFalse();
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
		String waMsgId = s(item(id, 0).get("wa_msg_id"));
		assertThat(waMsgId).isNotBlank();
		assertThat(contar("mensagem_enviada", "numero_id = ? AND wa_msg_id = ?", numA, waMsgId)).isEqualTo(1);
	}

	@Test
	void ca16_11_o_envio_so_acontece_depois_da_reserva_do_item_e_so_com_o_lote_em_andamento() {
		var estadoNoSendText = new AtomicReference<String>();
		long[] idDoLote = new long[1];
		evo.antesDeResponderSendText((pedido, id) -> estadoNoSendText.set(estados(idDoLote[0]).getFirst()
				+ "/" + itens(idDoLote[0]).getFirst().get("tentativas")));
		idDoLote[0] = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(estadoNoSendText.get()).as("durante o sendText o item esta enviando e tentativas = 1").isEqualTo("enviando/1");
	}

	@Test
	void ca16_11_com_sucesso_grava_atendente_evento_e_item_na_mesma_transacao_sem_mudar_o_estado() { // port: test_ca26_9_cria_a_conversa_do_par_...
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		Long c = conversaDoPar(numA, tel(1));
		assertThat(c).isNotNull();
		var conversa = conversaDe(c);
		assertThat(l(conversa.get("autorizada"))).isEqualTo(1);
		assertThat(conversa.get("destino_tipo")).isEqualTo("MODULO");
		assertThat(conversa.get("destino_modulo")).isEqualTo("atendimento");
		assertThat(conversa.get("tipo_jid")).isEqualTo("individual");
		var ms = mensagensDaConversa(c);
		assertThat(ms).hasSize(1);
		assertThat(ms.getFirst().get("papel")).isEqualTo("atendente");
		assertThat(exibido(ms.getFirst())).isEqualTo(TEXTO);
		assertThat(ms.getFirst().get("wa_msg_id")).isEqualTo(item(id, 0).get("wa_msg_id"));
		var ev = eventos(c).stream().filter(e -> "envio_em_massa".equals(e.get("tipo"))).toList();
		assertThat(ev).hasSize(1);
		var dados = JSON.readTree(s(ev.getFirst().get("dados_json")));
		assertThat(dados.path("lote_id").asLong()).isEqualTo(id);
		assertThat(dados.path("wa_msg_id").asString()).isEqualTo(s(ms.getFirst().get("wa_msg_id")));
		var linha = linhaDe(c);
		assertThat(linha.get("estado")).isEqualTo("ia");
		assertThat(linha.get("ultimo_humano_em")).isNull();
		assertThat(l(item(id, 0).get("conversa_id"))).isEqualTo(c);
		assertThat(l(item(id, 0).get("mensagem_id"))).isEqualTo(l(ms.getFirst().get("id")));
		assertThat(contar("atendimento_evento", "tipo = 'estado_alterado'")).isZero();
		assertThat(contar("atendimento_pedido", "")).as("nenhum pedido sombra (CA16.18)").isZero();
	}

	@Test
	void ca16_11_conversa_existente_e_reaproveitada_e_estado_humano_continua() { // port: test_ca26_9_conversa_existente_e_reaproveitada_...
		long c = semearConversa(numA, jidDe(tel(1)), "Cliente", "humano");
		jdbc.sql("UPDATE atendimento_conversa SET ultimo_humano_em = '2026-10-01T10:00:00' WHERE conversa_id = ?").param(c).update();
		novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(contar("conversa", "jid = ?", jidDe(tel(1)))).isEqualTo(1);
		assertThat(mensagensDaConversa(c)).hasSize(1);
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(c).get("ultimo_humano_em")).isEqualTo("2026-10-01T10:00:00");
	}

	@Test
	void ca16_11_mesmo_telefone_em_dois_numeros_sao_duas_conversas() { // port: test_ca26_9_mesmo_telefone_em_dois_numeros_...
		long la = novoLote("numeros", List.of(tel(1)));
		long lb = novoLote("numero_id", numB, "numeros", List.of(tel(1)));
		ciclo();
		Long ca = conversaDoPar(numA, tel(1));
		Long cb = conversaDoPar(numB, tel(1));
		assertThat(ca).isNotNull().isNotEqualTo(cb);
		assertThat(mensagensDaConversa(ca)).hasSize(1);
		assertThat(mensagensDaConversa(cb)).hasSize(1);
		assertThat(l(item(la, 0).get("conversa_id"))).isEqualTo(ca);
		assertThat(l(item(lb, 0).get("conversa_id"))).isEqualTo(cb);
	}

	@Test
	void ca16_11_texto_e_gravado_escapado_e_o_painel_mostra_o_original() { // port: test_ca26_9_texto_e_gravado_escapado_...
		String texto = "[imagem] foto\n[áudio] x\n[{\"a\": 1}]";
		novoLote("numeros", List.of(tel(1)), "texto", texto);
		ciclo();
		var m = mensagensDaConversa(conversaDoPar(numA, tel(1))).getFirst();
		assertThat(m.get("conteudo")).as("gravado escapado").isNotEqualTo(texto);
		assertThat(exibido(m)).isEqualTo(texto);
		assertThat(envios()).extracting(Enviado::text).containsExactly(texto);
	}

	@Test
	void ca16_11_eco_tardio_com_o_mesmo_id_continua_ignorado() { // port: test_ca26_7_eco_tardio_com_o_mesmo_id_...
		novoLote("numeros", List.of(tel(1)));
		ciclo();
		Long c = conversaDoPar(numA, tel(1));
		String wa = s(mensagensDaConversa(c).getFirst().get("wa_msg_id"));
		postar("atend-a", msg(jidDe(tel(1))).deMim().texto(TEXTO).chave("id", wa));
		aquietarAtendimento();
		assertThat(papeis(numA, jidDe(tel(1)))).containsExactly("atendente");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	@Test
	void ca16_11_eco_do_envio_durante_o_sendtext_nao_vira_mensagem_do_colaborador_nem_muda_o_estado() throws Exception { // port: test_ca26_7_eco_do_envio_em_massa_...
		var ecos = new ArrayList<Thread>();
		evo.antesDeResponderSendText((pedido, id) -> {
			var t = new Thread(() -> postar("atend-a", msg(jidDe(tel(1))).deMim().texto(TEXTO).chave("id", id)));
			ecos.add(t);
			t.start();
		});
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		for (var t : ecos) {
			t.join(java.time.Duration.ofSeconds(30));
		}
		aquietarAtendimento();
		Long c = conversaDoPar(numA, tel(1));
		assertThat(papeis(numA, jidDe(tel(1)))).containsExactly("atendente");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(linhaDe(c).get("ultimo_humano_em")).isNull();
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo = 'estado_alterado'", c)).isZero();
		assertThat(estados(id)).containsExactly("enviado");
	}

	@Test
	void ca16_11_lock_ocupado_o_item_volta_a_pendente_sem_tentativa_e_tenta_em_60_s_exatos() { // port: test_ca26_7_lock_ocupado_...
		esperaDoLock.espera = Duration.ofMillis(50);
		long c = semearConversa(numA, jidDe(tel(1)), "Cliente", "ia");
		long id = novoLote("numeros", List.of(tel(1)));
		locks.comLock(numA, jidDe(tel(1)), () -> ciclo());
		assertThat(totalDeEnvios()).isZero();
		assertThat(estados(id)).containsExactly("pendente");
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(60));
		assertThat(l(item(id, 0).get("tentativas"))).isZero();
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		assertThat(mensagensDaConversa(c)).isEmpty();
		em(59);
		assertThat(totalDeEnvios()).isZero();
		em(1);
		assertThat(enviados()).containsExactly(tel(1));
	}

	@Test
	void ca16_11_envio_do_lote_e_envio_pelo_painel_no_mesmo_jid_nao_se_atropelam() throws Exception { // port: test_ca26_7_envio_pelo_lote_e_mensagem_do_painel_...
		long c = semearConversa(numA, jidDe(tel(1)), "Cliente", "ia");
		novoLote("numeros", List.of(tel(1)));
		var tarefas = new ArrayList<java.util.concurrent.Callable<Object>>();
		tarefas.add(() -> post("/conversas/" + c + "/mensagens", json(Map.of("chave", chaveNova(), "texto", "do painel"))));
		tarefas.add(() -> ciclo());
		var r = emParalelo(tarefas);
		assertThat(((Resp) r.get(0)).status()).isEqualTo(201);
		assertThat(mensagensDaConversa(c)).extracting(m -> exibido(m)).containsExactlyInAnyOrder("do painel", TEXTO);
		assertThat(totalDeEnvios()).isEqualTo(2);
		assertThat(Math.max(evo.maxSimultaneoPara(jidDe(tel(1))), evo.maxSimultaneoPara(tel(1)))).as("um por vez").isEqualTo(1);
	}

	@Test
	void ca16_11_resposta_do_cliente_depois_do_lote_segue_o_fluxo_normal_da_12a() { // port: test_ca26_9_resposta_do_cliente_depois_do_lote_...
		novoLote("numeros", List.of(tel(1)));
		ciclo();
		postar("atend-a", msg(jidDe(tel(1))).texto("sim, quero").push("Cliente Exemplo"));
		esperarMensagens(numA, jidDe(tel(1)), 2);
		assertThat(papeis(numA, jidDe(tel(1))).subList(0, 2)).containsExactly("atendente", "user");
	}

	@Test
	void ca16_11_conversa_do_par_que_nao_e_do_atendimento_falha_sem_enviar() { // port: test_ca26_9_conversa_do_par_que_nao_e_do_atendimento_...
		long agente = semearAgente(1);
		long c = conversa(numA, jidDe(tel(1)), "individual", 1, "AGENTE", agente, 0, null);
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		assertThat(item(id, 0).get("estado")).isEqualTo("falhou");
		assertThat(item(id, 0).get("motivo")).isEqualTo("conversa_indisponivel");
		assertThat(totalDeEnvios()).isZero();
		assertThat(mensagensDaConversa(c)).isEmpty();
		em(300);
		assertThat(enviados()).containsExactly(tel(2));
	}

	@Test
	void ca16_11_conversa_nao_autorizada_falha_sem_enviar_e_conta_uma_falha() { // port: test_ca26_9_conversa_nao_autorizada_...
		long c = semearConversa(numA, jidDe(tel(1)), "Cliente", "ia");
		jdbc.sql("UPDATE conversa SET autorizada = 0 WHERE id = ?").param(c).update();
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(item(id, 0).get("estado")).isEqualTo("falhou");
		assertThat(item(id, 0).get("motivo")).isEqualTo("conversa_indisponivel");
		assertThat(totalDeEnvios()).isZero();
		assertThat(mensagensDaConversa(c)).isEmpty();
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(1);
	}
}
