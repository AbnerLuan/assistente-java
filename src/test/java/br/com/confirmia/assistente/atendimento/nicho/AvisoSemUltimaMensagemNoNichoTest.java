package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * Achado do code-review da VE (D12): num número com nicho aplicado, nenhum aviso ao grupo leva a "Última mensagem", seja qual for o motivo que a IA mandou; o
 * motivo é normalizado (minúsculas, sem acento, espaço e hífen viram "_") antes de virar a transferência automática; um número sem nicho fica como hoje.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class AvisoSemUltimaMensagemNoNichoTest extends BaseDoNicho {

	private static final String SAUDE = "estou grávida, posso fazer botox?";

	private void comNicho() {
		numeroComoNovo(numA);
		assertThat(status(aplicar(numA, "{\"nicho\":\"estetica\"}"))).isEqualTo(200);
		config(numA, "modo", "ia_primeiro");
	}

	private String avisoDe(String motivo) {
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir(motivo, "Vou verificar e já te retorno."));
		cicloCom(SAUDE);
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		return transferencias.textoDoAviso(convA(), null);
	}

	@Test
	void VE_D12_numero_com_nicho_motivo_com_espaco_e_acento_vira_automatica_e_o_aviso_nao_leva_a_ultima_mensagem() {
		comNicho();
		String aviso = avisoDe("Pergunta de saúde");
		assertThat(aviso).doesNotContain("Última mensagem").doesNotContain("grávida").contains("Motivo: pergunta de saúde (a equipe responde)");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("pergunta_de_saude");
		var evento = eventos(convA()).stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).findFirst().orElseThrow();
		assertThat(evento.get("origem")).isEqualTo("sistema");
	}

	@Test
	void VE_D12_numero_com_nicho_motivo_livre_da_IA_vira_rotulo_generico_e_nao_leva_a_ultima_mensagem() {
		comNicho();
		String aviso = avisoDe("cliente perguntou sobre gravidez");
		assertThat(aviso).doesNotContain("Última mensagem").doesNotContain("grávida").doesNotContain("gravidez").contains("Motivo: transferencia");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("transferencia");
		var evento = eventos(convA()).stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).findFirst().orElseThrow();
		assertThat(evento.get("origem")).isEqualTo("ia");
	}

	@Test
	void VE_D12_numero_sem_nicho_fica_como_hoje_motivo_livre_leva_a_ultima_mensagem() {
		config(numA, "modo", "ia_primeiro");
		String aviso = avisoDe("quer falar com pessoa");
		assertThat(aviso).contains("Última mensagem: \"" + SAUDE + "\"");
	}
}
