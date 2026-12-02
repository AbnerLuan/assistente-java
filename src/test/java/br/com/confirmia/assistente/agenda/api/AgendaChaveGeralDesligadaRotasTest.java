package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CAG3.16 (spec AG3): com a chave geral {@code assistente.agenda.ativo} desligada, mesmo com a função ligada para o cliente, as 16 rotas respondem 404 e o menu não traz a agenda. */
@TestPropertySource(properties = "assistente.agenda.ativo=false")
class AgendaChaveGeralDesligadaRotasTest extends BaseDoCalendario {

	@Override
	boolean agendaConfigurada() {
		return false;
	}

	@Test
	void cag3_16_com_a_chave_geral_desligada_todas_as_rotas_respondem_404() {
		var falhas = new ArrayList<String>();
		for (String[] rota : AgendaDesligadaRotasTest.ROTAS) {
			var resposta = pedirFora(rota[0], B + rota[1], responsavel, rota[2]);
			if (status(resposta) != 404) {
				falhas.add(rota[0] + " " + rota[1] + " -> " + status(resposta) + " " + texto(resposta));
			}
		}
		assertThat(falhas).isEmpty();
		var menu = new ArrayList<String>();
		corpo(pedirFora("GET", "/api/cliente/painel", responsavel, null)).get("menu").forEach(n -> menu.add(n.asString()));
		assertThat(menu).doesNotContain("agenda", "agenda-configurar");
	}
}
