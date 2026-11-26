package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * O webhook de cliente suspenso no ATENDIMENTO (spec F4, F4b, D14, CAF4.22a e CAF4.22b): a mensagem (texto e áudio) fica gravada com o evento e nada mais acontece:
 * nenhum pedido à empresa nem à Anthropic, nenhuma transcrição, nenhum envio nem "digitando", nenhum pedido agendado nem uso; a mesma mensagem reentregue não grava de novo.
 * Quando o cliente volta a ativo, as voltas do agendador não têm o que pegar e a próxima mensagem do contato é respondida uma vez pelo fluxo normal, com a suspensão no histórico.
 */
@Timeout(180)
class WebhookDeClienteSuspensoAtendimentoTest extends BaseDoAgendador {

	@BeforeEach
	void suspender() {
		ligar("ia_primeiro");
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

	private void nadaAlemDaGravacao() {
		assertThat(PonteDasFalsas.transcritorPedidos()).as("nenhuma transcrição").isZero();
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(empresa.quantos()).as("nenhum pedido à empresa").isZero();
		assertThat(envios()).as("nenhum envio").isEmpty();
		assertThat(evo.chamadas("presence")).as("nenhum digitando").isEmpty();
		assertThat(evo.chamadas("midia")).as("nenhum áudio baixado").isEmpty();
		assertThat(pedidos()).as("nenhum atendimento_pedido").isEmpty();
		assertThat(usos()).as("nenhum uso (custo zero)").isEmpty();
		assertThat(contar("mensagem_enviada", "")).isZero();
		assertThat(contar("atendimento_evento", "")).as("nenhum aviso nem evento").isZero();
	}

	@Test
	void caf4_22a_texto_de_cliente_suspenso_grava_o_evento_e_a_mensagem_e_nada_mais() {
		cliente("oi, estou escrevendo na suspensão");
		assentar();
		assertThat(contar("webhook_evento", "")).isEqualTo(1);
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(mensagensDe(numA, CLI).getFirst().get("conteudo").toString()).contains("oi, estou escrevendo na suspensão");
		vencer();
		assertThat(rodarAgendador()).as("o agendador não tem o que pegar").isZero();
		nadaAlemDaGravacao();
		assertThat(linhaDe(conversaId(numA, CLI)).get("responder_em")).as("nenhuma resposta agendada").isNull();
	}

	@Test
	void caf4_22a_audio_de_cliente_suspenso_e_gravado_sem_baixar_nem_transcrever() {
		postar("atend-a", msg(CLI).audio(5));
		esperarMensagens(numA, CLI, 1);
		assentar();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		nadaAlemDaGravacao();
	}

	@Test
	void caf4_22a_a_mesma_mensagem_reentregue_nao_grava_de_novo() {
		var m = msg(CLI, "SUSP-1").texto("uma vez só");
		postar("atend-a", m);
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", m);
		assentar();
		assertThat(contar("webhook_evento", "wa_msg_id = ?", "SUSP-1")).isEqualTo(1);
		assertThat(papeis(numA, CLI)).containsExactly("user");
	}

	@Test
	void caf4_22a_a_mensagem_do_atendente_e_o_chat_de_comandos_tambem_nao_enviam_nada() {
		cliente("oi");
		atendenteDiz("já te respondo pelo celular");
		esperarMensagens(numA, CLI, 2);
		assentar();
		assertThat(envios()).isEmpty();
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
	}

	@Test
	void caf4_22b_ao_voltar_a_ativo_nada_e_respondido_pela_suspensao_e_a_proxima_mensagem_e_respondida_uma_vez() {
		cliente("primeira, na suspensão");
		cliente("segunda, na suspensão");
		assentar();
		situacao("ativo");
		vencer(3600);
		assertThat(rodarAgendador()).as("nenhuma resposta pendente das mensagens da suspensão").isZero();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(pedidos()).isEmpty();
		// a próxima mensagem do mesmo contato segue o fluxo normal, e o turno lê as da suspensão como histórico
		empresa.responder("responder", java.util.Map.of("mensagens", java.util.List.of("oi, agora sim")));
		cliente("terceira, já ativo");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).as("respondida uma vez").isEqualTo(1);
		String enviado = empresa.pedidos().getFirst().toString();
		assertThat(enviado).contains("primeira, na suspensão").contains("segunda, na suspensão").contains("terceira, já ativo");
		vencer();
		assertThat(rodarAgendador()).as("e só uma").isZero();
	}

	@Test
	void caf4_22b_reentrega_depois_da_reativacao_do_evento_da_suspensao_que_ficou_recebido_so_grava() {
		// E chegou com o cliente suspenso (marca gravada) e o tratamento não terminou: ficou "recebido"
		var m = msg(CLI, "SUSP-REENTREGA").texto("escrita na suspensão, reentregue já ativo");
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em, suspenso) "
				+ "VALUES (?, ?, ?, 'recebido', CAST(? AS jsonb), 1, ?, true)")
				.params(numA, "SUSP-REENTREGA", agoraMais(0), m.json(), agoraMais(0)).update();
		situacao("ativo");
		vencer(11 * 60);
		postar("atend-a", m);
		esperarMensagens(numA, CLI, 1);
		assentar();
		vencer(3600);
		assertThat(rodarAgendador()).as("o agendador não tem o que pegar").isZero();
		assertThat(empresa.quantos()).as("nenhum pedido à empresa").isZero();
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(envios()).as("nenhum envio").isEmpty();
		assertThat(pedidos()).as("nenhum atendimento_pedido").isEmpty();
		assertThat(usos()).isEmpty();
		assertThat(papeis(numA, CLI)).as("só gravada, uma vez").containsExactly("user");
		assertThat(linhaDe(conversaId(numA, CLI)).get("responder_em")).as("nenhuma resposta agendada").isNull();
		assertThat(contar("webhook_evento", "wa_msg_id = ? AND estado = 'tratado'", "SUSP-REENTREGA")).isEqualTo(1);
	}
}
