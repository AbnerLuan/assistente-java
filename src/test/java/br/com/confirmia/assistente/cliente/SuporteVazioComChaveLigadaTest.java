package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** D3 (spec P): com a chave ligada e o WhatsApp do suporte vazio (o padrão), o app sobe e o painel só não mostra o link de suporte. */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.painel-cliente.suporte-whatsapp="})
class SuporteVazioComChaveLigadaTest extends BaseDoPainelDoCliente {

	@Test
	void sobe_e_o_painel_vem_sem_suporte() {
		var r = painelComo(usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente()));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("modo").asString()).isEqualTo("cliente");
		assertThat(corpo(r).get("suporte").isNull()).isTrue();
	}
}
