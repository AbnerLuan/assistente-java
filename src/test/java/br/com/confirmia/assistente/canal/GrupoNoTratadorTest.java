package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA08.18 (D10 passo 4): grupo. Sem responder_sempre, só segue se o bot foi mencionado (mentionedJid) ou respondido
 * (participant do contextInfo); tira a menção do bot do texto, normaliza os espaços por linha e recua as linhas ("\n  ").
 * Fonte: roteamento.py:456-476, test_webhook.py (test_grupo_*), test_volta5.py.
 */
@Timeout(90)
class GrupoNoTratadorTest extends BaseDoTratador {

	private static final String BOT = "@" + TEL1;
	private static final String OUTRA_PESSOA = "5500000000015@s.whatsapp.net";

	// port: test_grupo_sem_mencao_ignorado_e_nao_gravado
	@Test
	void ca08_18_sem_mencao_nem_resposta_nada_acontece_e_nada_e_gravado() {
		long g = grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).texto("conversa entre humanos"));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(contar("mensagem", "conversa_id = ?", g)).isZero();
		assertThat(fatos(g)).isEmpty();
	}

	// port: test_grupo_nao_mencionado_nao_cria_pendente_de_membro
	@Test
	void ca08_18_membro_do_grupo_nao_vira_pendente() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).texto("oi"));
		aquietar();
		assertThat(contar("conversa", "jid = ?", MEMBRO)).isZero();
	}

	// port: test_grupo_mencao_a_outra_pessoa_ignorada
	@Test
	void ca08_18_mencao_a_outra_pessoa_nao_conta() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando("@5500000000015 oi", OUTRA_PESSOA));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_mencao_ao_outro_numero_nao_conta e test_mencao_no_principal_ao_numero_b_nao_conta
	@Test
	void ca08_18_mencao_ao_outro_numero_do_bot_nao_conta() {
		numeroBeta();
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando("@" + TEL2 + " oi", JID2));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_grupo_mencao_ao_bot_responde
	@Test
	void ca08_18_mencao_ao_bot_segue_e_a_mencao_sai_do_texto() {
		long g = grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).push("Maria").mencionando(BOT + " que horas são?", JID1));
		esperarCerebro(1);
		var c = cerebro.chamadas().getFirst();
		assertThat(c.entrada().texto()).isEqualTo("que horas são?");
		assertThat(c.entrada().texto()).doesNotContain(BOT);
		assertThat(c.entrada().autorJid()).isEqualTo(MEMBRO);
		assertThat(c.entrada().autorNome()).isEqualTo("Maria");
		assertThat(c.contexto().conversa().id()).isEqualTo(g);
	}

	@Test
	void ca08_18_mencao_ao_bot_pelo_lid_conta() {
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID1, idPrincipal).update();
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando("@100000000000001 oi bot", LID1));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("oi bot");
	}

	// port: test_grupo_resposta_ao_bot_responde
	@Test
	void ca08_18_resposta_a_mensagem_do_bot_conta() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).respondendoA("e amanhã?", JID1));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("e amanhã?");
	}

	// port: test_grupo_resposta_a_outra_pessoa_ignorada
	@Test
	void ca08_18_resposta_a_outra_pessoa_nao_conta() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(JID2).respondendoA("concordo", OUTRA_PESSOA));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_18_resposta_a_mensagem_do_outro_numero_do_bot_nao_conta() {
		numeroBeta();
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).respondendoA("e amanhã?", JID2));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_18_o_context_info_pode_vir_no_nivel_de_data() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).texto("@" + TEL1 + " oi").dado("contextInfo", Map.of("mentionedJid", List.of(JID1))));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("oi");
	}

	// port: test_grupo_so_mencao_sem_texto_nao_chama_claude
	@Test
	void ca08_18_so_mencao_sem_texto_para_sem_nada() {
		long g = grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando(BOT, JID1));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(contar("mensagem", "conversa_id = ?", g)).isZero();
	}

	// port: test_corpo_so_quebras_em_grupo_nao_chama_ninguem
	@ParameterizedTest
	@ValueSource(strings = { "\n\n", " \n  \n ", "\r\n\r\n", "  ", "\u000b\u000c\u0085" })
	void ca08_18_corpo_so_de_quebras_nao_chama_ninguem(String corpo) {
		grupo(GRUPO, true);
		postar(msg(GRUPO).participant(MEMBRO).texto(corpo));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	private static Map<String, Object> comNulo(String chave) {
		var m = new java.util.HashMap<String, Object>();
		m.put(chave, null);
		return m;
	}

	// port: test_grupo_context_info_malformado
	static List<Object> malformados() {
		return Arrays.asList(
				comNulo("mentionedJid"),
				Map.of("mentionedJid", JID1),
				Map.of("mentionedJid", Arrays.asList(null, 1, Map.of("a", 1), List.of("x"))),
				Map.of("participant", List.of("lista")),
				Map.of("participant", Map.of("d", 1)),
				comNulo("participant"),
				List.of(),
				"texto");
	}

	@ParameterizedTest
	@MethodSource("malformados")
	void ca08_18_context_info_malformado_nao_quebra_e_nao_responde(Object contexto) {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).comContexto("oi", contexto));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(log.tem("ERROR", "")).as(log.tudo()).isFalse();
	}

	// port: test_grupo_ids_do_bot_vazio_ignora
	@Test
	void ca08_18_ids_do_bot_vazio_ignora_a_mencao() {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(idPrincipal).update();
		evo.instancia(principal(), "open", null);
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando(BOT + " oi", JID1));
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// port: test_grupo_responder_sempre
	@Test
	void ca08_18_com_responder_sempre_segue_sem_mencao() {
		grupo(GRUPO, true);
		postar(msg(GRUPO).participant(MEMBRO).texto("qualquer coisa"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("qualquer coisa");
	}

	// port: test_recuar_linhas_cada_quebra, test_recuar_linhas_todas_as_quebras_misturadas, test_corpo_multilinha_em_grupo_fica_recuado e test_mencao_sozinha_numa_linha_nao_deixa_linha_vazia
	static List<Object[]> corpos() {
		return List.of(
				new Object[] { "linha um\nlinha dois", "linha um\n  linha dois" },
				new Object[] { "um\r\ndois\rtres", "um\n  dois\n  tres" },
				new Object[] { "um\n\n\ndois", "um\n  dois" },
				new Object[] { "um dois tres\u0085quatro\u000bcinco\u000cseis", "um\n  dois\n  tres\n  quatro\n  cinco\n  seis" },
				new Object[] { "  recuo  original  \n   outra   ", "recuo  original  \n     outra" },
				new Object[] { "ação 🎉\nçãõ", "ação 🎉\n  çãõ" });
	}

	@ParameterizedTest
	@MethodSource("corpos")
	void ca08_18_em_grupo_as_linhas_ficam_recuadas_com_quebra_e_dois_espacos(String enviado, String esperado) {
		grupo(GRUPO, true);
		postar(msg(GRUPO).participant(MEMBRO).texto(enviado));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo(esperado);
	}

	// port: test_mencao_sozinha_numa_linha_nao_deixa_linha_vazia
	@Test
	void ca08_18_mencao_sozinha_numa_linha_nao_deixa_linha_vazia() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando("olá\n" + BOT + "\nmundo", JID1));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("olá\n  mundo");
	}

	@Test
	void ca08_18_com_responder_sempre_a_mencao_fica_no_texto() {
		grupo(GRUPO, true);
		postar(msg(GRUPO).participant(MEMBRO).mencionando("oi " + BOT + " tudo", JID1));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("oi " + BOT + " tudo");
	}

	@Test
	void ca08_18_com_mencao_os_espacos_de_cada_linha_sao_normalizados() {
		grupo(GRUPO, false);
		postar(msg(GRUPO).participant(MEMBRO).mencionando("oi " + BOT + "   tudo \t  bem\n   segunda    linha  ", JID1));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("oi tudo bem\n  segunda linha");
	}

	// port: test_grupo_antigo_com_hifen_tambem_recua
	@Test
	void ca08_18_grupo_antigo_com_hifen_tambem_recua() {
		String antigo = "5500000000001-1600000000@g.us";
		grupo(antigo, true);
		postar(msg(antigo).participant(MEMBRO).texto("um\ndois"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("um\n  dois");
		assertThat(cerebro.chamadas().getFirst().entrada().tipoJid()).isEqualTo("grupo");
	}

	// port: test_individual_multilinha_sem_recuo_nem_sufixo
	@Test
	void ca08_18_individual_multilinha_nao_recua() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).texto("um\n\ndois"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("um\n\ndois");
	}

	// port: test_legenda_multilinha_em_grupo_fica_recuada e test_individual_legenda_multilinha_sem_recuo
	@Test
	void ca08_18_legenda_de_imagem_multilinha_em_grupo_fica_recuada_e_no_individual_nao() {
		grupo(GRUPO, true);
		autorizada(CLIENTE);
		evo.midia("img".getBytes());
		postar(msg(GRUPO).participant(MEMBRO).imagem("linha 1\nlinha 2", "image/png"));
		postar(msg(CLIENTE).imagem("linha 1\n\nlinha 2", "image/png"));
		esperarCerebro(2);
		var porJid = new java.util.HashMap<String, String>();
		cerebro.chamadas().forEach(c -> porJid.put(c.entrada().jid(), c.entrada().texto()));
		assertThat(porJid.get(GRUPO)).isEqualTo("linha 1\n  linha 2");
		assertThat(porJid.get(CLIENTE)).isEqualTo("linha 1\n\nlinha 2");
	}

	@Test
	void ca08_18_o_grupo_nao_mistura_o_autor_nem_responde_em_outro_jid() {
		autorizada(CLIENTE);
		grupo(GRUPO, true);
		cerebro.responder("resposta do agente");
		postar(msg(GRUPO).participant(CLIENTE).texto("oi"));
		esperarEnvios(1);
		// port: test_participant_de_outro_grupo_nao_mistura
		assertThat(envios()).extracting(BaseDeEnvio.Enviado::number).containsOnly(GRUPO);
	}
}
