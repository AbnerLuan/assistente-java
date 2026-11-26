package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * CAV.3 (a resposta do contato encerra a sequência, a reentrega do webhook não duplica) e CAV.4 ("não quero" pela palavra e pela IA; "quero receber"
 * desfaz). O contato escreve pelo webhook de verdade (MockMvc), a IA é a Anthropic falsa e a Evolution é a falsa do loopback.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(300)
class RespostaEParadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	/** A conversa da spec, com a 1ª retomada já enviada na quarta ao meio-dia. */
	private long comRetomadaEnviada() {
		long c = retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(envios()).hasSize(1);
		return c;
	}

	private long respondidas(long c) {
		return contar("atendimento_evento", "conversa_id = ? AND tipo = 'retomada_respondida'", c);
	}

	private void contatoDiz(String texto) {
		cliente(texto);
		assentar();
	}

	// ---------------- CAV.3 ----------------

	@Test
	void cav3_1_a_resposta_do_contato_cancela_as_tentativas_seguintes_e_grava_retomada_respondida() {
		long c = comRetomadaEnviada();
		relogio.avancar(Duration.ofHours(2));
		contatoDiz("oi, pode sim! quanto custa?");
		assertThat(respondidas(c)).isEqualTo(1);
		// a 2ª (3 dias) e a 3ª (7 dias) venceriam: nenhuma sai, por mais que o tempo ande
		var saidas = andarPor(grade(QUARTA_12H.plusDays(1), QUARTA_12H.plusDays(12), Duration.ofHours(3)));
		assertThat(saidas).isEmpty();
		assertThat(envios()).as("só a 1ª retomada saiu").hasSize(1);
		assertThat(reservas()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "👍", "ok", "?", "   ", "Não", "a", "😡😡😡", "[áudio] oi", "<script>alert(1)</script>", "日本語のメッセージ" })
	void cav3_2_qualquer_texto_do_contato_conta_como_resposta(String texto) {
		long c = comRetomadaEnviada();
		cliente(texto.isBlank() ? "." : texto);
		assentar();
		assertThat(respondidas(c)).as("resposta: " + texto.length() + " caracteres").isEqualTo(1);
		assertThat(andarPor(grade(QUARTA_12H.plusDays(1), QUARTA_12H.plusDays(9), Duration.ofHours(6)))).isEmpty();
	}

	@Test
	void cav3_2_b_texto_enorme_do_contato_tambem_conta_como_resposta() {
		long c = comRetomadaEnviada();
		cliente("x".repeat(5000));
		assentar();
		assertThat(respondidas(c)).isEqualTo(1);
	}

	@Test
	void cav3_3_a_resposta_so_com_imagem_tambem_encerra_a_sequencia() {
		long c = comRetomadaEnviada();
		int antes = mensagensDe(numA, CLI).size();
		postar("atend-a", msg(CLI).imagem(null, "image/jpeg"));
		esperarMensagens(numA, CLI, antes + 1);
		assentar();
		assertThat(respondidas(c)).isEqualTo(1);
		assertThat(andarPor(grade(QUARTA_12H.plusDays(1), QUARTA_12H.plusDays(9), Duration.ofHours(6)))).isEmpty();
	}

	@Test
	void cav3_4_a_mesma_mensagem_reentregue_pelo_webhook_nao_grava_de_novo() {
		long c = comRetomadaEnviada();
		var mensagem = msg(CLI, "REENTREGA-1").texto("oi, tenho interesse");
		int antes = mensagensDe(numA, CLI).size();
		postar("atend-a", mensagem);
		esperarMensagens(numA, CLI, antes + 1);
		assentar();
		postar("atend-a", mensagem);
		postar("atend-a", mensagem);
		assentar();
		assertThat(mensagensDe(numA, CLI)).as("a mensagem entra uma vez").hasSize(antes + 1);
		assertThat(respondidas(c)).as("e a resposta é contada uma vez").isEqualTo(1);
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo LIKE 'retomada%'", c)).isEqualTo(2); // retomada_enviada + retomada_respondida
	}

	@Test
	void cav3_5_a_segunda_mensagem_do_contato_nao_conta_outra_resposta() {
		long c = comRetomadaEnviada();
		contatoDiz("oi");
		contatoDiz("e então?");
		contatoDiz("alguém aí?");
		assertThat(respondidas(c)).isEqualTo(1);
	}

	@Test
	void cav3_6_escrever_sem_ter_recebido_retomada_nao_conta_como_resposta() {
		long c = retomavel(CLI);
		relogio.definir(QUARTA_12H.minusDays(1));
		contatoDiz("oi de novo");
		assertThat(respondidas(c)).isZero();
	}

	@Test
	void cav3_7_a_resposta_depois_de_mais_de_7_dias_da_retomada_nao_conta_como_responderam() {
		long c = comRetomadaEnviada();
		relogio.definir(QUARTA_12H.plusDays(8));
		contatoDiz("oi, vi só agora");
		assertThat(respondidas(c)).isZero();
	}

	@Test
	void cav3_8_a_resposta_ate_6_dias_depois_ainda_conta() {
		long c = comRetomadaEnviada();
		relogio.definir(QUARTA_12H.plusDays(6));
		contatoDiz("oi, vi só agora");
		assertThat(respondidas(c)).isEqualTo(1);
	}

	@Test
	void cav3_9_depois_que_a_ia_responde_a_resposta_uma_nova_sequencia_recomeca_da_1a_tentativa() {
		long c = comRetomadaEnviada();
		relogio.avancar(Duration.ofHours(1));
		contatoDiz("quanto custa o botox?");
		assertThat(respondidas(c)).isEqualTo(1);
		// a IA responde e o contato some outra vez: a sequência nova conta da última mensagem da IA, com a tentativa 1
		relogio.avancar(Duration.ofMinutes(5));
		semearMensagem(c, "assistant", "R$ 900 a sessão.", F.format(relogio()));
		LocalDateTime inicio = relogio();
		var saidas = andarPor(grade(inicio, inicio.plusDays(2).withHour(23), Duration.ofMinutes(30)));
		assertThat(saidas).hasSize(1);
		assertThat(textosEnviados()).containsExactly("Oi! Ainda posso te ajudar?", "Oi! Ainda posso te ajudar?");
		assertThat(contar("retomada_envio", "tentativa = 1")).isEqualTo(2);
		assertThat(reservas()).isEqualTo(2);
	}

	// ---------------- CAV.4 ----------------

	@ParameterizedTest
	@ValueSource(strings = { "Não quero mais", "PARE!", "sair", "  Sair.  ", "STOP", "nao quero", "Não tenho interesse", "me tira da lista!!!", "REMOVER",
			"descadastrar", "chega", "para de mandar", "NÃO ME MANDE MAIS", "sem interesse", "parar", "Sair 😡" })
	void cav4_1_palavra_de_saida_marca_o_contato_com_origem_palavra_e_as_tentativas_param(String texto) {
		long c = comRetomadaEnviada();
		contatoDiz(texto);
		assertThat(contar("contato_sem_retomada", "")).as(texto).isEqualTo(1);
		assertThat(jdbc.sql("SELECT origem FROM contato_sem_retomada WHERE numero_id = ? AND jid = ?").params(numA, CLI).query(String.class).single())
				.isEqualTo("palavra");
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo = 'retomada_recusada'", c)).isEqualTo(1);
		// nem se a IA falar de novo e o contato sumir: a marca vale para o contato, não para a sequência
		semearMensagem(c, "assistant", "Tudo bem, sem problemas.", F.format(relogio().plusMinutes(1)));
		assertThat(andarPor(grade(QUARTA_12H.plusDays(1), QUARTA_12H.plusDays(20), Duration.ofHours(4)))).isEmpty();
		assertThat(envios()).hasSize(1);
	}

	@Test
	void cav4_2_a_ia_responde_normalmente_a_mensagem_de_pare() {
		comRetomadaEnviada();
		PonteDasFalsas.nuvemRoteiro(Nuvem.responder("Combinado, não envio mais mensagens."));
		cliente("PARE!");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).contains("Combinado, não envio mais mensagens.");
		assertThat(contar("contato_sem_retomada", "")).isEqualTo(1);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
	}

	@ParameterizedTest
	@ValueSource(strings = { "não quero preenchimento, quero botox", "quero saber mais", "sair de casa hoje não dá, qual o valor?", "Não", "nao", "mais",
			"pare de falar do preço e me diga o horário", "quero receber o orçamento por e-mail", "paraquedas", "estou saindo agora" })
	void cav4_3_frase_que_nao_e_uma_saida_nao_marca_ninguem(String texto) {
		long c = comRetomadaEnviada();
		contatoDiz(texto);
		assertThat(contar("contato_sem_retomada", "")).as(texto).isZero();
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo = 'retomada_recusada'", c)).isZero();
	}

	@Test
	void cav4_3_b_frase_longa_que_so_comeca_com_uma_palavra_de_saida_nao_marca() {
		comRetomadaEnviada();
		contatoDiz("sair ".repeat(9));
		contatoDiz("pare ".repeat(8).strip() + " de ligar");
		assertThat(contar("contato_sem_retomada", "")).isZero();
	}

	@Test
	void cav4_4_sem_interesse_da_ia_marca_com_origem_ia_mesmo_sem_palavra_de_saida() {
		long c = comRetomadaEnviada();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(Map.of("acao", "responder", "mensagens", List.of("Tudo bem!"), "sem_interesse", true)));
		cliente("agora não é um bom momento, obrigada");
		vencer();
		rodarAgendador();
		assertThat(jdbc.sql("SELECT origem FROM contato_sem_retomada WHERE numero_id = ? AND jid = ?").params(numA, CLI).query(String.class).single())
				.isEqualTo("ia");
		assertThat(enviadasAo(CLI)).contains("Tudo bem!");
		assertThat(andarPor(grade(QUARTA_12H.plusDays(2), QUARTA_12H.plusDays(20), Duration.ofHours(4)))).isEmpty();
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo = 'retomada_recusada'", c)).isEqualTo(1);
	}

	@Test
	void cav4_5_sem_interesse_falso_ou_ausente_nao_marca() {
		comRetomadaEnviada();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(Map.of("acao", "responder", "mensagens", List.of("Claro!"), "sem_interesse", false)));
		cliente("quanto custa?");
		vencer();
		rodarAgendador();
		assertThat(contar("contato_sem_retomada", "")).isZero();
		PonteDasFalsas.nuvemRoteiro(Nuvem.responder("Posso ajudar."));
		cliente("e o preenchimento?");
		vencer();
		rodarAgendador();
		assertThat(contar("contato_sem_retomada", "")).isZero();
	}

	@Test
	void cav4_6_sem_interesse_com_tipo_errado_nao_marca_e_nao_derruba_o_pedido() {
		comRetomadaEnviada();
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(Map.of("acao", "responder", "mensagens", List.of("Claro!"), "sem_interesse", "true")));
		cliente("quanto custa?");
		vencer();
		rodarAgendador();
		assertThat(contar("contato_sem_retomada", "")).as("só o booleano true marca").isZero();
	}

	@Test
	void cav4_7_quero_receber_desfaz_a_marca_e_a_retomada_volta_a_valer() {
		long c = comRetomadaEnviada();
		contatoDiz("PARE");
		assertThat(contar("contato_sem_retomada", "")).isEqualTo(1);
		contatoDiz("Quero receber!");
		assertThat(contar("contato_sem_retomada", "")).isZero();
		// uma conversa nova com a IA e o contato some: a retomada volta a sair
		LocalDateTime agora = relogio().plusHours(1);
		relogio.definir(agora);
		semearMensagem(c, "assistant", "Que bom, é só chamar!", F.format(agora));
		var saidas = andarPor(grade(agora, agora.plusDays(3), Duration.ofMinutes(30)));
		assertThat(saidas).isNotEmpty();
	}

	@Test
	void cav4_8_quero_receber_sem_marca_previa_nao_quebra_nada() {
		comRetomadaEnviada();
		contatoDiz("quero receber");
		assertThat(contar("contato_sem_retomada", "")).isZero();
	}

	@Test
	void cav4_9_parar_duas_vezes_deixa_uma_marca_e_um_evento() {
		long c = comRetomadaEnviada();
		contatoDiz("PARE");
		contatoDiz("pare");
		contatoDiz("sair");
		assertThat(contar("contato_sem_retomada", "")).isEqualTo(1);
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo = 'retomada_recusada'", c)).isEqualTo(1);
	}

	@Test
	void cav4_10_a_marca_vale_para_o_numero_e_o_contato_o_mesmo_jid_em_outro_numero_continua_retomavel() {
		comRetomadaEnviada();
		ligarRetomada(numB, TENTATIVAS, "09:00", "19:00", "[\"seg\",\"ter\",\"qua\",\"qui\",\"sex\",\"sab\"]");
		long cb = retomavel(numB, CLI, SEGUNDA_1830);
		contatoDiz("PARE");
		assertThat(contar("contato_sem_retomada", "numero_id = ?", numA)).isEqualTo(1);
		assertThat(contar("contato_sem_retomada", "numero_id = ?", numB)).isZero();
		relogio.definir(QUARTA_12H.plusDays(1));
		assertThat(laco.voltar()).as("a conversa do mesmo jid no número B segue na retomada").isEqualTo(1);
		assertThat(contar("retomada_envio", "conversa_id = ?", cb)).isEqualTo(1);
	}

	@Test
	void cav4_11_a_marca_nao_expira_com_o_tempo() {
		long c = comRetomadaEnviada();
		contatoDiz("PARE");
		relogio.definir(QUARTA_12H.plusDays(400));
		semearMensagem(c, "assistant", "ok", F.format(relogio()));
		semearMensagem(c, "user", "oi", F.format(relogio().minusMinutes(10)));
		assertThat(laco.voltar()).isZero();
		assertThat(contar("contato_sem_retomada", "")).isEqualTo(1);
	}

	@Test
	void cav4_12_o_texto_decomposto_nfd_e_a_caixa_alta_tambem_casam() {
		comRetomadaEnviada();
		contatoDiz("NA\u0303O QUERO MAIS");
		assertThat(contar("contato_sem_retomada", "")).isEqualTo(1);
	}
}
