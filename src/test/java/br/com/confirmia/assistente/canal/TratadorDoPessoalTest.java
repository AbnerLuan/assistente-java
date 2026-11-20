package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;


/**
 * CA08.17, CA08.20, CA08.21 e CA08.26 (D10, D11, D12): o tratador do PESSOAL chamado dentro do lock com a conversa relida:
 * autorização, destino, tipos sem texto, agente inexistente ou inativo e os ganchos de teste. Entra pelo receptor do webhook.
 * Fonte: roteamento.py:426-520, agentes.py:1027-1037, test_webhook.py (autorização, destino, sem texto).
 */
@Timeout(90)
class TratadorDoPessoalTest extends BaseDoTratador {

	private static final String AGENTE_RUIM = "Conversa %s aponta para o agente %s, inexistente ou inativo";

	@org.springframework.beans.factory.annotation.Autowired
	private org.springframework.context.ApplicationContext contexto;

	// CA08.29 (espelho do ATENDIMENTO): no PESSOAL o TratadorDoPessoal substitui o bean de TratadoresPadrao
	@Test
	void ca08_29_no_pessoal_ha_um_tratador_do_pessoal() {
		var tratadores = contexto.getBeansOfType(br.com.confirmia.assistente.webhook.TratadorDeMensagem.class).values();
		assertThat(tratadores).anyMatch(t -> t.getClass().getSimpleName().contains("TratadorDoPessoal"));
	}

	// --- CA08.17: autorização ---

	// port: test_conversa_nao_autorizada_ignorada
	@Test
	void ca08_17_nao_autorizada_atualiza_ultima_mensagem_em_loga_e_nao_envia_nada() {
		long c = conversa(idPrincipal, CLIENTE, "individual", 0, "AGENTE", agenteAtivo(), 0, null);
		assertThat(conversaDe(c).get("ultima_mensagem_em")).isNull();
		avancar(90);
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> conversaDe(c).get("ultima_mensagem_em") != null, 10);
		aquietar();
		assertThat(conversaDe(c).get("ultima_mensagem_em")).isEqualTo(agoraMais(0));
		assertThat(log.tem("INFO", "Ignorada: conversa " + CLIENTE + " não autorizada")).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(servico.chamadas()).isEmpty();
		assertThat(contar("mensagem", "conversa_id = ?", c)).isZero();
	}

	// port: test_nao_autorizada_nao_executa_comando
	@ParameterizedTest
	@ValueSource(strings = { "ANOTAR segredo", "LIMPAR", "MEMORIA", "ESQUECER 1" })
	void ca08_17_nao_autorizada_nao_executa_comando(String texto) {
		long c = conversa(idPrincipal, CLIENTE, "individual", 0, "AGENTE", agenteAtivo(), 0, null);
		semearFato(c, "fato existente");
		jdbc.sql("UPDATE conversa SET contexto_desde_id = 5 WHERE id = ?").param(c).update();
		postar(msg(CLIENTE).texto(texto));
		aquietar();
		assertThat(fatos(c)).containsExactly("fato existente");
		assertThat(conversaDe(c).get("contexto_desde_id")).isEqualTo(5);
		assertThat(envios()).isEmpty();
	}

	// port: test_audio_de_conversa_nao_autorizada_nao_avisa e test_audio_de_jid_desconhecido_nao_baixa
	@Test
	void ca08_17_nao_autorizada_nao_avisa_nem_baixa_audio_e_jid_desconhecido_tambem_nao() {
		conversa(idPrincipal, CLIENTE, "individual", 0, "AGENTE", agenteAtivo(), 0, null);
		postar(msg(CLIENTE).audio("x"));
		postar(msg(TERCEIRO).audio(5));
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(transcritor.recebidos()).isEmpty();
		// o jid desconhecido vira pendente (spec 03), sem resposta
		assertThat(contar("conversa", "numero_id = ? AND jid = ? AND autorizada = 0", idPrincipal, TERCEIRO)).isEqualTo(1);
	}

	@Test
	void ca08_17_conversa_autorizada_segue_ate_o_cerebro_do_agente() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).texto("qual a capital da França?"));
		esperarCerebro(1);
		assertThat(cerebro.textos()).containsExactly("qual a capital da França?");
		assertThat(envios()).isEmpty();
	}

	// --- CA08.17: destino ---

	// port: test_autorizada_sem_destino_nao_quebra
	@Test
	void ca08_17_destino_nulo_loga_warning_e_nao_envia() {
		conversa(idPrincipal, CLIENTE, "individual", 1, null, null, 0, null);
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "autorizada, mas sem destino válido"), 10);
		assertThat(log.tem("WARNING", "Conversa " + CLIENTE + " autorizada, mas sem destino válido (None)")).as(log.tudo()).isTrue();
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(servico.chamadas()).isEmpty();
	}

	// port: test_destino_com_tipo_desconhecido_no_banco
	@Test
	void ca08_17_destino_desconhecido_no_banco_loga_warning_com_o_repr_e_nao_envia() {
		conversa(idPrincipal, CLIENTE, "individual", 1, "INVENTADO", 1L, 0, null);
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "autorizada, mas sem destino válido"), 10);
		assertThat(log.tem("WARNING", "Conversa " + CLIENTE + " autorizada, mas sem destino válido ('INVENTADO')"))
			.as(log.tudo()).isTrue();
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_17_destino_modulo_no_pessoal_e_sem_destino_valido() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'individual', 'MODULO', 'atendimento', 1, '2026-10-01T00:00:00')").params(idPrincipal, CLIENTE).update();
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "autorizada, mas sem destino válido ('MODULO')"), 10);
		aquietar();
		assertThat(envios()).isEmpty();
	}

	// port: test_audio_de_servico_encaminha_transcricao
	@Test
	void ca08_17_servico_recebe_a_entrada_no_formato_do_para_servico() {
		long s = semearServico(1);
		conversa(idPrincipal, CLIENTE, "individual", 1, "SERVICO", s, 0, null);
		postar(msg(CLIENTE, "MSG-SERV").texto("  pro serviço  ").push("Maria"));
		esperarAte(() -> servico.chamadas().size() == 1, 10);
		var chamada = servico.chamadas().getFirst();
		Map<String, Object> corpo = chamada.entrada().paraServico();
		assertThat(corpo.keySet()).containsExactly("jid", "tipo_jid", "autor_jid", "autor_nome", "tipo", "texto", "mensagem_id",
				"timestamp");
		assertThat(corpo.get("jid")).isEqualTo(CLIENTE);
		assertThat(corpo.get("tipo_jid")).isEqualTo("individual");
		assertThat(corpo.get("autor_jid")).isEqualTo(CLIENTE);
		assertThat(corpo.get("autor_nome")).isEqualTo("Maria");
		assertThat(corpo.get("tipo")).isEqualTo("texto");
		assertThat(corpo.get("texto")).isEqualTo("pro serviço");
		assertThat(corpo.get("mensagem_id")).isEqualTo("MSG-SERV");
		assertThat(((Number) corpo.get("timestamp")).longValue()).isEqualTo(1_700_000_000L);
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// port: test_destino_servico_ignora_limite
	@Test
	void ca08_17_destino_servico_ignora_o_limite_diario() {
		long s = semearServico(1);
		long c = conversa(idPrincipal, CLIENTE, "individual", 1, "SERVICO", s, 0, 0.0);
		inserirUso(c, CLIENTE, 10.0, hoje() + "T09:00:00");
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> servico.chamadas().size() == 1, 10);
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca08_17_audio_de_servico_encaminha_a_transcricao() {
		long s = semearServico(1);
		conversa(idPrincipal, CLIENTE, "individual", 1, "SERVICO", s, 0, null);
		transcritor.devolver("falado");
		postar(msg(CLIENTE).audio(3.7));
		esperarAte(() -> servico.chamadas().size() == 1, 10);
		assertThat(servico.chamadas().getFirst().entrada().texto()).isEqualTo("falado");
		assertThat(servico.chamadas().getFirst().entrada().tipo()).isEqualTo("audio");
	}

	// --- CA08.20: tipos sem texto ---

	static List<Object[]> semTexto() {
		var oi = Map.of("conversation", "oi");
		return List.of(
				new Object[] { Map.of("stickerMessage", Map.of()), "stickerMessage" },
				new Object[] { Map.of("videoMessage", Map.of()), "videoMessage" },
				new Object[] { Map.of("documentMessage", Map.of("fileName", "a.pdf")), "documentMessage" },
				new Object[] { oi, null },
				new Object[] { oi, 5 },
				new Object[] { oi, "tipoInventado" },
				new Object[] { Map.of("conversation", "   \n\t  "), "conversation" },
				new Object[] { Map.of("conversation", 123), "conversation" },
				new Object[] { Map.of("extendedTextMessage", Map.of("text", List.of("x"))), "extendedTextMessage" },
				new Object[] { List.of("nao", "objeto"), "conversation" },
				new Object[] { "texto solto", "conversation" },
				new Object[] { Map.of(), "conversation" });
	}

	// port: test_mensagem_sem_texto_ou_tipo_estranho_nao_quebra
	@ParameterizedTest
	@MethodSource("semTexto")
	void ca08_20_sem_texto_ou_tipo_estranho_para_sem_envio_e_sem_erro(Object message, Object messageType) {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).cru(message, messageType));
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(servico.chamadas()).isEmpty();
		assertThat(log.tem("ERROR", "")).as(log.tudo()).isFalse();
	}

	@Test
	void ca08_20_message_ausente_para_sem_envio_e_sem_erro() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).semMessage());
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(log.tem("ERROR", "")).as(log.tudo()).isFalse();
	}

	@Test
	void ca08_20_figurinha_e_video_sem_legenda_nao_chegam_ao_cerebro_mas_video_com_texto_estranho_idem() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).cru(Map.of("videoMessage", Map.of("caption", "legenda de video")), "videoMessage"));
		aquietar();
		// só texto, extendedTextMessage e legenda de imagem viram texto: a legenda de vídeo não
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// --- CA08.21: agente ---

	// port: test_agente_inexistente_ou_inativo
	@Test
	void ca08_21_agente_inativo_loga_warning_e_nao_envia() {
		long inativo = semearAgente(0);
		conversa(idPrincipal, CLIENTE, "individual", 1, "AGENTE", inativo, 0, null);
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "inexistente ou inativo"), 10);
		assertThat(log.tem("WARNING", AGENTE_RUIM.formatted(CLIENTE, inativo))).as(log.tudo()).isTrue();
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_21_agente_inexistente_loga_warning_e_comando_tambem_nao_roda() {
		long c = conversa(idPrincipal, CLIENTE, "individual", 1, "AGENTE", 9999L, 0, null);
		postar(msg(CLIENTE).texto("ANOTAR deve ser ignorado"));
		esperarAte(() -> log.tem("WARNING", AGENTE_RUIM.formatted(CLIENTE, 9999)), 10);
		aquietar();
		assertThat(fatos(c)).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// --- CA08.26: o que os ganchos de teste recebem ---

	@Test
	void ca08_26_o_cerebro_recebe_contexto_e_entrada_com_todos_os_campos() {
		long c = autorizada(CLIENTE);
		postar(msg(CLIENTE, "MSG-CAMPOS").texto("  olá,  mundo  ").push("Maria Silva"));
		esperarCerebro(1);
		var chamada = cerebro.chamadas().getFirst();
		var ctx = chamada.contexto();
		assertThat(ctx.conversa().id()).isEqualTo(c);
		assertThat(ctx.conversa().jid()).isEqualTo(CLIENTE);
		assertThat(ctx.numero().id()).isEqualTo(idPrincipal);
		assertThat(ctx.numero().instancia()).isEqualTo(principal());
		assertThat(ctx.canal()).isNotNull();
		var e = chamada.entrada();
		assertThat(e.jid()).isEqualTo(CLIENTE);
		assertThat(e.tipoJid()).isEqualTo("individual");
		assertThat(e.autorJid()).isEqualTo(CLIENTE);
		assertThat(e.autorNome()).isEqualTo("Maria Silva");
		assertThat(e.tipo()).isEqualTo("texto");
		assertThat(e.texto()).isEqualTo("olá,  mundo");
		assertThat(e.mensagemId()).isEqualTo("MSG-CAMPOS");
		assertThat(e.timestamp()).isEqualTo(1_700_000_000L);
		assertThat(chamada.imagem()).isNull();
	}

	static List<Object[]> nomes() {
		return List.of(
				new Object[] { "Maria", "Maria" },
				new Object[] { "Ma\nria", "Ma ria" },
				new Object[] { "  Maria   Silva  ", "Maria Silva" },
				new Object[] { "", "5500000000010" },
				new Object[] { "   ", "5500000000010" },
				new Object[] { "​ㅤ", "5500000000010" },
				new Object[] { Map.of("x", 1), "5500000000010" },
				new Object[] { 42, "5500000000010" },
				new Object[] { "A‮B", "A B" },
				new Object[] { "Marçal 😀", "Marçal 😀" });
	}

	// port: test_push_tipo_estranho_cai_na_parte_local, test_push_so_espacos_nao_vira_nome, test_push_com_quebra_de_linha_nao_forja_outra_fala
	@ParameterizedTest
	@MethodSource("nomes")
	void ca08_26_autor_nome_e_o_push_name_limpo_ou_o_numero(Object push, String esperado) {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).push(push).texto("oi"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().autorNome()).isEqualTo(esperado);
	}

	@Test
	void ca08_26_sem_push_name_o_autor_nome_e_o_numero() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).semPush().texto("oi"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().autorNome()).isEqualTo("5500000000010");
	}

	// port: test_alt_invalido_sem_push_vira_participante
	@Test
	void ca08_26_em_grupo_com_autor_invalido_e_sem_push_o_nome_e_participante_e_o_autor_vazio() {
		grupo(GRUPO, true);
		postar(msg(GRUPO).participant("abc").semPush().texto("oi grupo"));
		esperarCerebro(1);
		var e = cerebro.chamadas().getFirst().entrada();
		assertThat(e.autorJid()).isEmpty();
		assertThat(e.autorNome()).isEqualTo("Participante");
		assertThat(e.tipoJid()).isEqualTo("grupo");
		assertThat(e.jid()).isEqualTo(GRUPO);
	}

	// port: test_participant_valido_sem_push_usa_parte_local e test_lid_com_alt_valido_sem_push_usa_parte_local_do_alt
	@Test
	void ca08_26_em_grupo_o_autor_vem_do_participant_ou_do_participant_alt_quando_e_lid() {
		grupo(GRUPO, true);
		postar(msg(GRUPO).participant(MEMBRO).semPush().texto("um"));
		postar(msg(GRUPO).participant("777@lid").participantAlt(HUMANO).semPush().texto("dois"));
		esperarCerebro(2);
		var porTexto = new java.util.HashMap<String, br.com.confirmia.assistente.webhook.Entrada>();
		cerebro.chamadas().forEach(c -> porTexto.put(c.entrada().texto(), c.entrada()));
		assertThat(porTexto.get("um").autorJid()).isEqualTo(MEMBRO);
		assertThat(porTexto.get("um").autorNome()).isEqualTo("5500000000013");
		assertThat(porTexto.get("dois").autorJid()).isEqualTo(HUMANO);
		assertThat(porTexto.get("dois").autorNome()).isEqualTo("5500000000012");
	}

	// port: test_resolver_autor_individual_ignora_participant e test_individual_com_participant_estranho_autor_e_o_jid
	@Test
	void ca08_26_em_individual_o_autor_e_o_jid_mesmo_com_participant() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).participant(MEMBRO).texto("oi"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().autorJid()).isEqualTo(CLIENTE);
	}

	static List<Object[]> timestamps() {
		return List.of(
				new Object[] { 1_700_000_000, 1_700_000_000L },
				new Object[] { 0, 0L },
				new Object[] { "1700000000", null },
				new Object[] { 1.5, null },
				new Object[] { 1.0, null },
				new Object[] { List.of(1), null },
				new Object[] { null, null },
				new Object[] { true, true });
	}

	// port: test_push_name_e_timestamp_com_tipo_errado (isinstance(..., int) do Python, bool incluso)
	@ParameterizedTest
	@MethodSource("timestamps")
	void ca08_26_timestamp_so_vale_se_for_inteiro_como_o_isinstance_int_do_python(Object enviado, Object esperado) {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).timestamp(enviado).texto("oi"));
		esperarCerebro(1);
		Object ts = cerebro.chamadas().getFirst().entrada().paraServico().get("timestamp");
		if (esperado == null) {
			assertThat(ts).isNull();
		}
		else if (esperado instanceof Boolean b) {
			assertThat(ts).isEqualTo(b);
		}
		else {
			assertThat(((Number) ts).longValue()).isEqualTo((Long) esperado);
		}
	}

	// port: test_push_name_e_timestamp_com_tipo_errado (key.id que não é string)
	@Test
	void ca08_26_key_id_que_nao_e_string_vira_mensagem_id_vazio_e_a_mensagem_segue() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).chave("id", List.of("nao", "string")).texto("oi"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().mensagemId()).isEmpty();
	}

	@Test
	void ca08_26_texto_e_aparado_como_o_strip_do_python() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).texto(" \u0085 oi  　"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("oi");
	}

	@Test
	void ca08_26_extended_text_message_tambem_vira_texto() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).estendida("com link https://example.com"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("com link https://example.com");
	}

	// port: test_unicode_no_texto
	@ParameterizedTest
	@ValueSource(strings = { "ação çãõ é", "🎉🔥👨‍👩‍👧", "مرحبا بالعالم", "‮RTL override" })
	void ca08_26_unicode_chega_intacto_ao_cerebro(String texto) {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).texto(texto));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo(texto);
	}

	@Test
	void ca08_26_texto_enorme_chega_inteiro() {
		autorizada(CLIENTE);
		String enorme = "x".repeat(200_000);
		postar(msg(CLIENTE).texto(enorme));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).hasSize(200_000);
	}

	// --- ocupação do banco e do lock enquanto o cérebro trabalha ---

	@Test
	void ca08_17_o_tratador_roda_dentro_do_lock_da_conversa_e_o_solta_no_fim() {
		autorizada(CLIENTE);
		var estavaOcupado = new java.util.concurrent.atomic.AtomicBoolean();
		cerebro.aoReceber(c -> estavaOcupado.set(locks.ocupado(idPrincipal, CLIENTE)));
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		esperarAte(() -> locks.quantos() == 0, 10);
		assertThat(estavaOcupado.get()).isTrue();
	}

	@Test
	void ca08_17_a_conversa_e_relida_dentro_do_lock_e_apagada_no_meio_nao_trata() {
		long c = autorizada(CLIENTE);
		// o lock da conversa fica preso pelo teste; a conversa é apagada enquanto o webhook espera
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var soltar = new java.util.concurrent.CountDownLatch(1);
		var t = Thread.ofVirtual().start(() -> locks.comLock(idPrincipal, CLIENTE, () -> {
			segurando.countDown();
			try {
				soltar.await(20, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		try {
			org.assertj.core.api.Assertions.assertThat(await(segurando)).isTrue();
			postar(msg(CLIENTE).texto("oi"));
			esperarAte(() -> contar("webhook_evento", "numero_id = ?", idPrincipal) == 1, 10);
			jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
		}
		finally {
			soltar.countDown();
			try {
				t.join(10_000);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
		}
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	private static boolean await(java.util.concurrent.CountDownLatch latch) {
		try {
			return latch.await(10, java.util.concurrent.TimeUnit.SECONDS);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
			return false;
		}
	}
}
