package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * CAV.13 (D12.1): a IA que transfere com o motivo {@code pergunta_de_saude} faz uma transferência automática (origem {@code sistema}), com o rótulo "pergunta
 * de saúde (a equipe responde)", que aparece na contagem de motivos; a mensagem ao cliente sai e o motivo nunca vai ao cliente. Um motivo livre da IA segue como
 * "pedida pela empresa".
 */
@Timeout(240)
class TransferenciaPorSaudeTest extends BaseDaNuvem {

	@Test
	void cav13_1_o_motivo_pergunta_de_saude_e_automatico_com_o_rotulo_novo() {
		config(numA, "modo", "ia_primeiro");
		decide(Nuvem.transferir("pergunta_de_saude", "A equipe vai te responder sobre isso."));
		cicloCom("posso fazer isso estando grávida?");
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("pergunta_de_saude");
		var evento = eventos(convA()).stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).findFirst().orElseThrow();
		assertThat(evento.get("origem")).isEqualTo("sistema");
		assertThat(transferencias.motivoDaConversa(convA(), "pergunta_de_saude")).isEqualTo("pergunta de saúde (a equipe responde)");
		assertThat(enviadasAo(CLI)).containsExactly("A equipe vai te responder sobre isso.");
	}

	@Test
	void cav13_2_o_rotulo_esta_nas_automaticas_e_na_contagem_de_motivos() {
		assertThat(Transferencias.AUTOMATICAS).containsEntry("pergunta_de_saude", "pergunta de saúde (a equipe responde)");
		assertThat(ContagemDeTransferencias.ROTULOS).containsEntry("pergunta_de_saude", "pergunta de saúde (a equipe responde)");
		assertThat(ContagemDeTransferencias.grupoDaTransferencia("sistema", "{\"motivo\": \"pergunta_de_saude\"}")).isEqualTo("pergunta_de_saude");
	}

	@Test
	void cav13_3_outro_motivo_da_ia_segue_pedida_pela_empresa() {
		config(numA, "modo", "ia_primeiro");
		decide(Nuvem.transferir("quer falar com pessoa", "Já chamo alguém."));
		cicloCom("quero falar com uma pessoa");
		var evento = eventos(convA()).stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).findFirst().orElseThrow();
		assertThat(evento.get("origem")).isEqualTo("ia");
		assertThat(transferencias.motivoDaConversa(convA(), "quer falar com pessoa")).isEqualTo("quer falar com pessoa");
	}

	/** CAAJ.1 e CAAJ.2: na nuvem o cliente lê a frase configurada na tela, não a que a IA escreveu; na pergunta de saúde vale a da IA. */
	@Test
	void caaj_1_na_nuvem_sai_a_mensagem_configurada_e_nao_a_que_a_ia_escreveu() {
		String configurada = "Perfeito! Já anotei e estou passando para a nossa recepção.";
		config(numA, "modo", "ia_primeiro", "mensagem_transferencia", configurada);
		decide(Nuvem.transferir("quer agendar", "Vou verificar e já te retorno."));
		cicloCom("quero agendar uma consulta");
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(enviadasAo(CLI)).containsExactly(configurada);
	}

	@Test
	void caaj_2_na_pergunta_de_saude_sai_a_frase_da_ia_e_sem_ela_a_configurada() {
		config(numA, "modo", "ia_primeiro", "mensagem_transferencia", "Passei para a equipe.");
		decide(Nuvem.transferir("pergunta_de_saude", "Vou verificar e já te retorno."));
		cicloCom("posso fazer isso estando grávida?");
		assertThat(enviadasAo(CLI)).containsExactly("Vou verificar e já te retorno.");
		jdbc.sql("DELETE FROM conversa WHERE jid = ?").param(CLI).update();
		decide(Nuvem.transferir("pergunta_de_saude", null));
		cicloCom("e amamentando?");
		assertThat(enviadasAo(CLI)).endsWith("Passei para a equipe.");
	}

	/** CAAJ.5: a clínica nasce com a frase do modelo ainda por escrever; o marcador nunca chega ao cliente. */
	@Test
	void caaj_5_a_mensagem_com_marcador_do_modelo_da_lugar_a_padrao() {
		config(numA, "modo", "ia_primeiro", "mensagem_transferencia", "Vou confirmar com a equipe. [A JU ESCREVE]");
		decide(Nuvem.transferir("quer agendar", "Já chamo alguém."));
		cicloCom("quero agendar uma consulta");
		assertThat(enviadasAo(CLI)).containsExactly(ConfigDoAtendimento.MENSAGEM_TRANSFERENCIA_PADRAO);
	}

	private void decide(Nuvem... respostas) {
		br.com.confirmia.assistente.agentes.PonteDasFalsas.nuvemRoteiro(respostas);
	}
}
