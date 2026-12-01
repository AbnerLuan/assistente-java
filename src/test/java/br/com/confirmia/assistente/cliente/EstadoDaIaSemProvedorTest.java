package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/** CAU5.4.4 (spec U5 lote 2): sem provedor de IA no servidor o cliente vê "indisponível" (como o envio), com frase de cliente, e o passo não fecha. */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class EstadoDaIaSemProvedorTest extends BaseDoPainelDoCliente {

	@Test
	void cau5_4_4_sem_provedor_o_painel_do_cliente_concorda_com_o_envio() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET ia_base = E'## Serviços e preços\nLimpeza de pele: R$ 150' WHERE numero_id = 201");
		JsonNode ia = corpo(painelComo(token)).get("ia_por_numero").get(0);
		assertThat(ia.get("responde").asBoolean()).isFalse();
		assertThat(ia.get("motivo").asString()).isEqualTo("sem_provedor");
		assertThat(ia.get("frase").asString()).isEqualTo("A IA está indisponível agora; fale com a gente");
		for (JsonNode p : corpo(painelComo(token)).get("primeiros_passos")) {
			if ("ia".equals(p.get("passo").asString())) {
				assertThat(p.get("feito").asBoolean()).isFalse();
			}
		}
	}
}
