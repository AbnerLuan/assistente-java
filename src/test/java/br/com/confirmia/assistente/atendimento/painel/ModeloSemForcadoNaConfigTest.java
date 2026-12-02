package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.painel.AnthropicFalsa;

/** CAF3.1 e CAF2.2 sem a nuvem (lista de reserva): os modelos sem ferramenta forçada dão 422 e a Anthropic não é chamada. */
class ModeloSemForcadoNaConfigTest extends BaseDoPainelDoAtendimento {

	@Test
	void caf3_1_reserva_nao_aceita_opus_5_5_nem_fable_5_1() {
		int pedidosAntes = AnthropicFalsa.compartilhada().pedidos().size();
		for (String id : new String[]{"claude-opus-5-5", "claude-fable-5-1", "claude-sonnet-5-5"}) {
			var r = put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"" + id + "\"}");
			assertThat(r.status()).as(id).isEqualTo(422);
			assertThat(r.detail()).isEqualTo("modelo de IA desconhecido: escolha um da lista");
		}
		assertThat(put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-opus-5\"}").status()).isEqualTo(200);
		assertThat(AnthropicFalsa.compartilhada().pedidos()).as("a falsa é compartilhada: nenhum pedido novo").hasSize(pedidosAntes);
	}
}
