package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * CAG3.16 (spec AG3, DAG2.4): com a função extra desligada para o cliente, todas as rotas do calendário respondem 404 (mesmo para quem tem a função de painel) e o menu fica como antes: sem o item
 * {@code agenda} nem {@code agenda-configurar}. A chave geral desligada é coberta por {@link AgendaChaveGeralDesligadaRotasTest}.
 */
class AgendaDesligadaRotasTest extends BaseDoCalendario {

	/** Método, rota (depois de {@code /api/cliente/agenda}) e corpo de cada uma das 16 rotas do calendário. */
	static final List<String[]> ROTAS = List.of(new String[]{"GET", "", null}, new String[]{"GET", "/compromissos?de=2026-10-16&ate=2026-10-16", null},
			new String[]{"GET", "/bloqueios?de=2026-10-16&ate=2026-10-16", null}, new String[]{"GET", "/horarios?servico_id=1&data=2026-10-16", null},
			new String[]{"GET", "/hoje", null},
			new String[]{"POST", "/compromissos/previa", "{}"}, new String[]{"POST", "/compromissos", "{}"},
			new String[]{"POST", "/compromissos/1/mover", "{}"},
			new String[]{"POST", "/compromissos/1/cancelar", "{}"}, new String[]{"POST", "/compromissos/1/aprovar", null},
			new String[]{"POST", "/compromissos/1/confirmar", null},
			new String[]{"POST", "/compromissos/1/atendido", null}, new String[]{"POST", "/compromissos/1/falta", null},
			new String[]{"POST", "/bloqueios/previa", "{}"},
			new String[]{"POST", "/bloqueios", "{}"}, new String[]{"DELETE", "/bloqueios/1", null});

	@Test
	void cag3_16_com_a_funcao_extra_desligada_as_16_rotas_respondem_404_e_o_menu_fica_como_antes() {
		assertThat(ROTAS).hasSize(16);
		// ligada: nenhuma é 404 (as de escrita com corpo vazio dão 422, e as de id inexistente, 404 só depois de passar pelo portão)
		assertThat(status(get(responsavel, ""))).isEqualTo(200);
		var menuLigado = menu(responsavel);
		assertThat(menuLigado).contains("agenda");

		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":false,\"motivo\":\"desligar para o teste\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var falhas = new ArrayList<String>();
		for (String[] rota : ROTAS) {
			var resposta = pedirFora(rota[0], B + rota[1], responsavel, rota[2]);
			if (status(resposta) != 404 || !corpo(resposta).get("detail").asString().equals("Not Found")) {
				falhas.add(rota[0] + " " + rota[1] + " -> " + status(resposta) + " " + texto(resposta));
			}
		}
		assertThat(falhas).isEmpty();
		assertThat(menu(responsavel)).doesNotContain("agenda", "agenda-configurar");
		assertThat(menu(recepcao)).doesNotContain("agenda", "agenda-configurar");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2")).isEqualTo("0");
	}

	private List<String> menu(String token) {
		var r = pedirFora("GET", "/api/cliente/painel", token, null);
		var itens = new ArrayList<String>();
		corpo(r).get("menu").forEach(n -> itens.add(n.asString()));
		return itens;
	}
}
