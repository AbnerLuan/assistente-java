package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico;

/**
 * O webhook de cliente suspenso no PESSOAL (spec F4, F4b, D14, CAF4.22a e CAF4.22b): na conversa de agente a mensagem (texto e áudio) fica gravada no histórico e o
 * evento no {@code webhook_evento}, e nada mais acontece: nenhuma chamada ao cérebro, ao serviço, ao transcritor nem à mídia, nenhum envio nem comando, nenhum uso; a mesma
 * mensagem reentregue não grava de novo. Quando o cliente volta a ativo, nada é respondido pelas gravadas e a próxima mensagem é tratada pelo fluxo normal.
 */
@Timeout(90)
class WebhookDeClienteSuspensoPessoalTest extends BaseDoTratador {

	@Autowired
	RepositorioDoHistorico historico;

	private long conversa;

	@BeforeEach
	void suspender() {
		conversa = autorizada(CLIENTE);
		situacao("suspenso");
	}

	/** O próximo contexto do Spring sobe conferindo que o cliente da instalação está ativo (CAF2.14): o banco compartilhado não pode ficar suspenso. */
	@AfterEach
	void reativar() {
		situacao("ativo");
	}

	private static void situacao(String situacao) {
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = '" + situacao + "' WHERE id = 1");
	}

	private void esperarGravar(int mensagens) {
		esperarAte(() -> contar("mensagem", "conversa_id = ?", conversa) >= mensagens, 15);
		dormir(400);
		esperarAte(() -> locks.quantos() == 0, 15);
	}

	private void nadaAlemDaGravacao() {
		assertThat(cerebro.chamadas()).as("nenhum turno de agente").isEmpty();
		assertThat(servico.chamadas()).isEmpty();
		assertThat(transcritor.recebidos()).as("nenhuma transcrição").isEmpty();
		assertThat(evo.chamadas("midia")).as("nenhuma mídia baixada").isEmpty();
		assertThat(evo.chamadas("presence")).as("nenhum digitando").isEmpty();
		assertThat(envios()).as("nenhum envio").isEmpty();
		assertThat(contar("uso", "")).as("custo zero").isZero();
		assertThat(contar("mensagem", "papel = 'assistant'")).isZero();
		assertThat(contar("mensagem_enviada", "")).isZero();
	}

	@Test
	void caf4_22a_texto_de_cliente_suspenso_grava_o_evento_e_a_mensagem_e_nada_mais() {
		postar(msg(CLIENTE, "SUSP-1").texto("oi, escrevendo na suspensão"));
		esperarGravar(1);
		assertThat(eventosRegistrados(idPrincipal, "SUSP-1")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT conteudo FROM mensagem WHERE conversa_id = ? AND papel = 'user'").param(conversa).query(String.class).single())
				.contains("oi, escrevendo na suspensão");
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22a_audio_de_cliente_suspenso_e_gravado_sem_baixar_nem_transcrever() {
		transcritor.devolver("falado");
		postar(msg(CLIENTE, "SUSP-AUDIO").audio(5));
		esperarGravar(1);
		assertThat(eventosRegistrados(idPrincipal, "SUSP-AUDIO")).isEqualTo(1);
		assertThat(contar("mensagem", "conversa_id = ? AND papel = 'user'", conversa)).isEqualTo(1);
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22a_comando_de_memoria_na_suspensao_nao_e_executado_nem_gravado_como_fala() {
		semearFato(conversa, "fato existente");
		postar(msg(CLIENTE, "SUSP-CMD").texto("ANOTAR não deve anotar"));
		postar(msg(CLIENTE, "SUSP-LIMPAR").texto("LIMPAR"));
		postar(msg(CLIENTE, "SUSP-OK").texto("fala normal"));
		esperarGravar(1);
		assertThat(contar("mensagem", "conversa_id = ?", conversa)).as("só a fala normal; os comandos não viram histórico").isEqualTo(1);
		assertThat(fatos(conversa)).containsExactly("fato existente");
		assertThat(jdbc.sql("SELECT contexto_desde_id FROM conversa WHERE id = ?").param(conversa).query(Long.class).single())
				.as("o corte do contexto não mexeu (LIMPAR não rodou)").isZero();
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22a_agente_inativo_e_imagem_de_tipo_nao_suportado_nao_gravam_porque_o_responder_nao_gravaria() {
		long inativa = conversa(idPrincipal, TERCEIRO, "individual", 1, "AGENTE", semearAgente(0), 0, null);
		postar(msg(TERCEIRO, "SUSP-INATIVO").texto("o agente está inativo"));
		postar(msg(CLIENTE, "SUSP-BMP").imagem("olha", "image/bmp"));
		postar(msg(CLIENTE, "SUSP-PNG").imagem("olha", "image/png"));
		esperarGravar(1);
		assertThat(contar("mensagem", "conversa_id = ?", inativa)).as("agente inativo: nada gravado").isZero();
		assertThat(contar("mensagem", "conversa_id = ?", conversa)).as("só a imagem de tipo suportado").isEqualTo(1);
		assertThat(eventosRegistrados(idPrincipal, "SUSP-BMP")).as("o evento, esse, fica gravado").isEqualTo(1);
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22a_em_grupo_o_texto_de_nao_admin_que_parece_comando_e_fala_normal_e_grava() {
		long g = grupo(GRUPO, true);
		postar(msg(GRUPO, "SUSP-GRUPO").participant(MEMBRO).texto("ANOTAR isto é só conversa"));
		esperarAte(() -> contar("mensagem", "conversa_id = ?", g) >= 1, 15);
		dormir(400);
		assertThat(contar("mensagem", "conversa_id = ?", g)).isEqualTo(1);
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22a_a_mesma_mensagem_reentregue_nao_grava_de_novo() {
		var m = msg(CLIENTE, "SUSP-DUP").texto("uma vez só");
		postar(m);
		esperarGravar(1);
		postar(m);
		dormir(500);
		esperarAte(() -> locks.quantos() == 0, 15);
		assertThat(contar("mensagem", "conversa_id = ?", conversa)).isEqualTo(1);
		assertThat(eventosRegistrados(idPrincipal, "SUSP-DUP")).isEqualTo(1);
	}

	@Test
	void caf4_22a_conversa_nao_cadastrada_vira_pendente_como_hoje_e_nada_responde() {
		postar(msg(TERCEIRO).texto("quem sou eu"));
		esperarAte(() -> contar("conversa", "numero_id = ? AND jid = ?", idPrincipal, TERCEIRO) == 1, 15);
		dormir(300);
		assertThat(contar("mensagem", "")).isZero();
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22b_ao_voltar_a_ativo_nada_e_respondido_pelas_gravadas_e_a_proxima_mensagem_e_tratada_uma_vez() {
		postar(msg(CLIENTE, "SUSP-1").texto("primeira, na suspensão"));
		esperarGravar(1);
		situacao("ativo");
		dormir(300);
		nadaAlemDaGravacao();
		List<String> historicoDoTurno = new CopyOnWriteArrayList<>();
		cerebro.aoReceber(c -> historico.janela(c.contexto().conversa().id(), 80).forEach(m -> historicoDoTurno.add(m.conteudo())));
		postar(msg(CLIENTE, "ATIVO-1").texto("segunda, já ativo"));
		esperarCerebro(1);
		aquietar();
		assertThat(historicoDoTurno).as("o histórico que o turno recebe traz a mensagem da suspensão (CAF4.22b)")
				.anyMatch(c -> c.contains("primeira, na suspensão"));
		assertThat(cerebro.chamadas()).as("tratada uma vez pelo fluxo normal").hasSize(1);
		assertThat(cerebro.textos()).containsExactly("segunda, já ativo");
		assertThat(contar("mensagem", "conversa_id = ? AND conteudo LIKE '%primeira, na suspensão%'", conversa)).as("a gravada na suspensão segue no histórico")
				.isEqualTo(1);
	}

	@Test
	void caf4_22b_reentrega_depois_da_reativacao_do_evento_da_suspensao_que_ficou_recebido_so_grava() {
		// E chegou com o cliente suspenso (marca gravada) e o tratamento não terminou: ficou "recebido"
		var m = msg(CLIENTE, "SUSP-REENTREGA").texto("escrita na suspensão, reentregue já ativo");
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em, suspenso) "
				+ "VALUES (?, ?, ?, 'recebido', CAST(? AS jsonb), 1, ?, true)")
				.params(idPrincipal, "SUSP-REENTREGA", agoraMais(0), m.json(), agoraMais(0)).update();
		situacao("ativo");
		avancar(11 * 60);
		postar(m);
		esperarAte(() -> contar("mensagem", "conversa_id = ? AND papel = 'user'", conversa) >= 1, 15);
		dormir(400);
		esperarAte(() -> locks.quantos() == 0, 15);
		assertThat(cerebro.chamadas()).as("nenhum turno do cérebro").isEmpty();
		assertThat(envios()).as("nenhum envio").isEmpty();
		assertThat(contar("mensagem_enviada", "")).isZero();
		assertThat(contar("uso", "")).isZero();
		assertThat(contar("mensagem", "conversa_id = ? AND papel = 'user' AND conteudo LIKE '%escrita na suspensão%'", conversa)).as("só gravada, uma vez")
				.isEqualTo(1);
		assertThat(contar("mensagem", "papel = 'assistant'")).isZero();
		assertThat(contar("webhook_evento", "wa_msg_id = ? AND estado = 'tratado'", "SUSP-REENTREGA")).isEqualTo(1);
	}
}
