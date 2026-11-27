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

	private void decide(Nuvem... respostas) {
		br.com.confirmia.assistente.agentes.PonteDasFalsas.nuvemRoteiro(respostas);
	}
}
