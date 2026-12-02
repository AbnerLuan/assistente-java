package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * CAG3.7 (spec AG3, DAG3.1 e DAG3.2): quem tem {@code agenda} ver lê tudo e recebe 403 nos {@code POST} e no {@code DELETE}; quem edita opera; quem não tem a função recebe 403 em tudo; o menu de cada um
 * (o item {@code agenda}, ou {@code agenda-configurar} só para quem edita {@code cliente_config} e não tem a função) e {@code pode_configurar}, {@code pode_avisar_contato} e {@code pode_abrir_conversa}.
 */
class PermissoesDoCalendarioTest extends BaseDoCalendario {

	private static final List<String> LEITURAS = List.of("", "/compromissos?de=2026-10-16&ate=2026-10-16", "/bloqueios?de=2026-10-16&ate=2026-10-16", "/hoje");

	private List<String> menu(String token) {
		var r = pedirFora("GET", "/api/cliente/painel", token, null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var itens = new java.util.ArrayList<String>();
		corpo(r).get("menu").forEach(n -> itens.add(n.asString()));
		return itens;
	}

	@Test
	void cag3_7_quem_so_ve_le_tudo_e_recebe_403_nos_posts_e_no_delete() {
		for (String rota : LEITURAS) {
			assertThat(status(get(soVer, rota))).as(rota).isEqualTo(200);
		}
		assertThat(status(get(soVer, "/horarios?servico_id=" + limpeza + "&data=2026-10-16"))).isEqualTo(200);
		var bloqueio = post(recepcao, "/bloqueios", "{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-10-20\",\"ate\":\"2026-10-20\",\"motivo\":\"\"}");
		long compromisso = marcar("2026-10-16T10:00", "Ana Teste").get("id").asLong();
		for (String rota : List.of("/compromissos/previa", "/compromissos", "/compromissos/" + compromisso + "/mover",
				"/compromissos/" + compromisso + "/cancelar",
				"/compromissos/" + compromisso + "/aprovar", "/compromissos/" + compromisso + "/confirmar", "/compromissos/" + compromisso + "/atendido",
				"/compromissos/" + compromisso + "/falta", "/bloqueios/previa", "/bloqueios")) {
			assertThat(status(post(soVer, rota, "{}"))).as("POST " + rota).isEqualTo(403);
		}
		assertThat(status(pedirFora("DELETE", B + "/bloqueios/" + corpo(bloqueio).get("id").asLong(), soVer, null))).isEqualTo(403);
	}

	@Test
	void cag3_7_quem_nao_tem_a_funcao_recebe_403_em_tudo() {
		for (String rota : LEITURAS) {
			assertThat(status(get(semFuncao, rota))).as(rota).isEqualTo(403);
		}
		assertThat(status(post(semFuncao, "/compromissos", corpoDeMarcar(limpeza, "2026-10-16T10:00", "Ana Teste")))).isEqualTo(403);
		assertThat(status(pedirFora("DELETE", B + "/bloqueios/1", semFuncao, null))).isEqualTo(403);
	}

	@Test
	void cag3_7_a_recepcao_opera_e_nao_configura_o_responsavel_configura_e_o_menu_de_cada_um() {
		assertThat(status(post(recepcao, "/compromissos", corpoDeMarcar(limpeza, "2026-10-16T10:00", "Ana Teste")))).isEqualTo(201);
		var recepcaoVe = corpo(get(recepcao, ""));
		assertThat(recepcaoVe.get("pode_configurar").asBoolean()).isFalse();
		assertThat(recepcaoVe.get("pode_avisar_contato").asBoolean()).isTrue();
		assertThat(recepcaoVe.get("pode_abrir_conversa").asBoolean()).isTrue();
		var responsavelVe = corpo(get(responsavel, ""));
		assertThat(responsavelVe.get("pode_configurar").asBoolean()).isTrue();
		var soVeVe = corpo(get(soVer, ""));
		assertThat(soVeVe.get("pode_avisar_contato").asBoolean()).isFalse();
		assertThat(corpo(get(semEnvio, "")).get("pode_avisar_contato").asBoolean()).as("sem atendimento_envio não avisa o contato").isFalse();

		assertThat(menu(recepcao)).contains("agenda").doesNotContain("agenda-configurar");
		assertThat(menu(soVer)).contains("agenda").doesNotContain("agenda-configurar");
		assertThat(menu(responsavel)).contains("agenda");
		assertThat(menu(semFuncao)).as("sem agenda, mas edita cliente_config: o item de configurar").contains("agenda-configurar").doesNotContain("agenda");
	}
}
