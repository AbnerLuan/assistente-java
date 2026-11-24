package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.painel.BaseDePainel;

/**
 * CA05.6: desativar ou excluir um agente que ainda é destino de conversa dá 409 {@code Ainda é destino de: [...]. Mude o
 * destino delas antes.} com a lista no {@code repr} do Python; depois de mudar o destino, passa. A checagem olha só o
 * tipo AGENTE (não o serviço de mesmo id) e só ao desativar (um agente já inativo continua editável). Portado de
 * test_painel_api.py (desativar agente em uso), test_api.py (apagar em uso) e test_volta6.py.
 */
class AgentesDestinoTest extends BaseDePainel {

	private static final String JID1 = "5500000000001@s.whatsapp.net";
	private static final String JID2 = "120363000000000002@g.us";
	private static final String JID3 = "5500000000003@s.whatsapp.net";

	private long numero;

	@BeforeEach
	void numeroDasConversas() {
		numero = principal("teste");
	}

	private static String em_uso(String... jids) {
		return "Ainda é destino de: " + br.com.confirmia.assistente.base.texto.PythonTexto.reprDaLista(List.of(jids))
				+ ". Mude o destino delas antes.";
	}

	private MvcResult desativar(long id, String nome) {
		return put("/api/agentes/" + id, tokenDoDono(), mapa("nome", nome, "system_prompt", "p", "ativo", false));
	}

	@Test
	void ca05_6_desativar_agente_em_uso_da_409_com_a_lista_e_nao_aplica_nada_nem_o_rename() {
		long id = agente("J");
		conversa(numero, JID1, "AGENTE", id, 1, "2026-10-12T09:00:00");
		var antes = linhaDoAgente(id);
		var r = desativar(id, "J2");
		espera(r, 409, em_uso(JID1));
		assertThat(linhaDoAgente(id)).isEqualTo(antes);
		assertThat(linhaDoAgente(id)).containsEntry("ativo", 1L).containsEntry("nome", "J");
		// port: test_desativar_agente_em_uso_409_e_continua_ativo
	}

	@Test
	void ca05_6_a_lista_cita_todas_as_conversas_em_ordem_de_id_inclusive_as_pendentes() {
		long id = agente("J");
		conversa(numero, JID2, "AGENTE", id, 1, null);
		conversa(numero, JID1, "AGENTE", id, 0, null);
		conversa(numero, JID3, "AGENTE", id, 1, null);
		espera(desativar(id, "J"), 409, em_uso(JID2, JID1, JID3));
		espera(apagar("/api/agentes/" + id, tokenDoDono()), 409, em_uso(JID2, JID1, JID3));
		assertThat(linhaDoAgente(id)).isNotNull();
		// port: test_desativar_agente_em_uso_por_pendente_tambem_409, test_apagar_agente_em_uso_por_pendente_desautorizada_409
	}

	@Test
	void ca05_6_excluir_agente_em_uso_da_409_e_o_agente_continua() {
		long id = agente("J");
		conversa(numero, JID1, "AGENTE", id, 1, null);
		espera(apagar("/api/agentes/" + id, tokenDoDono()), 409, em_uso(JID1));
		assertThat(linhaDoAgente(id)).isNotNull();
		// port: test_apagar_agente_em_uso_409
	}

	@Test
	void ca05_6_a_lista_vai_no_repr_do_python_com_aspas_barra_e_nao_ascii() {
		long id = agente("J");
		String aspa = "o'jid@s.whatsapp.net";
		String barra = "a\\b@s.whatsapp.net";
		String acento = "çãoé@s.whatsapp.net";
		String ambas = "a'b\"c@s.whatsapp.net";
		for (String jid : new String[]{aspa, barra, acento, ambas}) {
			conversa(numero, jid, "AGENTE", id, 1, null);
		}
		espera(apagar("/api/agentes/" + id, tokenDoDono()), 409,
				"Ainda é destino de: [\"o'jid@s.whatsapp.net\", 'a\\\\b@s.whatsapp.net', 'çãoé@s.whatsapp.net', "
						+ "'a\\'b\"c@s.whatsapp.net']. Mude o destino delas antes.");
		// D9: o repr de lista de str do Python
	}

	@Test
	void ca05_6_depois_de_mudar_o_destino_desativar_e_excluir_passam() {
		long id = agente("J");
		long outro = agente("Outro");
		long c = conversa(numero, JID1, "AGENTE", id, 1, null);
		espera(desativar(id, "J"), 409, em_uso(JID1));
		jdbc.sql("UPDATE conversa SET destino_id = ? WHERE id = ?").params(outro, c).update();
		var r = desativar(id, "J");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ativo").asBoolean()).isFalse();
		assertThat(status(apagar("/api/agentes/" + id, tokenDoDono()))).isEqualTo(204);
		// o novo destino agora é quem está em uso
		espera(apagar("/api/agentes/" + outro, tokenDoDono()), 409, em_uso(JID1));
		// port: test_desativar_servico_depois_de_mudar_destino_da_conversa (a versão do agente)
	}

	@Test
	void ca05_6_depois_de_apagar_a_conversa_passa() {
		long id = agente("J");
		long c = conversa(numero, JID1, "AGENTE", id, 1, null);
		espera(apagar("/api/agentes/" + id, tokenDoDono()), 409, em_uso(JID1));
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
		assertThat(status(apagar("/api/agentes/" + id, tokenDoDono()))).isEqualTo(204);
	}

	@Test
	void ca05_6_editar_agente_em_uso_sem_desativar_pode() {
		long id = agente("J");
		conversa(numero, JID1, "AGENTE", id, 1, null);
		var r = put("/api/agentes/" + id, tokenDoDono(), mapa("nome", "Novo", "system_prompt", "q"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("Novo");
		// port: test_editar_agente_em_uso_sem_desativar_pode
	}

	@Test
	void ca05_6_agente_ja_inativo_em_uso_continua_editavel_inclusive_mantendo_inativo() {
		long id = agente("J", "p", "m", "[]", 0);
		conversa(numero, JID1, "AGENTE", id, 1, null);
		var r = put("/api/agentes/" + id, tokenDoDono(), mapa("nome", "J", "system_prompt", "novo", "ativo", false));
		assertThat(status(r)).isEqualTo(200);
		// port: test_agente_ja_inativo_em_uso_continua_editavel
	}

	@Test
	void ca05_6_reativar_um_agente_em_uso_nao_e_barrado() {
		long id = agente("J", "p", "m", "[]", 0);
		conversa(numero, JID1, "AGENTE", id, 1, null);
		var r = put("/api/agentes/" + id, tokenDoDono(), mapa("nome", "J", "system_prompt", "p", "ativo", true));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("ativo").asBoolean()).isTrue();
	}

	@Test
	void ca05_6_servico_de_mesmo_id_como_destino_nao_conta_para_o_agente() {
		long id = agente("J");
		// força o mesmo id numérico num serviço
		long s = servico("S");
		jdbc.sql("UPDATE servico SET id = ? WHERE id = ?").params(id, s).update();
		conversa(numero, JID1, "SERVICO", id, 1, null);
		assertThat(status(desativar(id, "J"))).isEqualTo(200);
		assertThat(status(apagar("/api/agentes/" + id, tokenDoDono()))).isEqualTo(204);
		// port: test_desativar_agente_usado_so_por_servico_de_mesmo_id_pode
	}

	@Test
	void ca05_6_conversa_sem_destino_ou_de_outro_agente_nao_barra() {
		long id = agente("J");
		long outro = agente("Outro");
		conversa(numero, JID1, null, null, 0, null);
		conversa(numero, JID2, "AGENTE", outro, 1, null);
		assertThat(status(desativar(id, "J"))).isEqualTo(200);
		assertThat(status(apagar("/api/agentes/" + id, tokenDoDono()))).isEqualTo(204);
	}

	@Test
	void ca05_6_duas_desativacoes_do_mesmo_agente_em_uso_dao_409_sem_mudar_nada() {
		long id = agente("J");
		conversa(numero, JID1, "AGENTE", id, 1, null);
		for (int i = 0; i < 2; i++) {
			assertThat(status(desativar(id, "J"))).isEqualTo(409);
		}
		assertThat(linhaDoAgente(id)).containsEntry("ativo", 1L);
	}
}
