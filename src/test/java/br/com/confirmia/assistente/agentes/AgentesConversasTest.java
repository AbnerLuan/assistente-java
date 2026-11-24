package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.painel.BaseDePainel;
import tools.jackson.databind.JsonNode;

/**
 * CA05.8: {@code GET /api/agentes/{id}/conversas} exige a função {@code conversas} com {@code ver} (com só
 * {@code agentes} ver, 403 {@code conversas}) e devolve as conversas cujo destino é o agente, no formato e na ordem do
 * Python (a consulta compartilhada com a spec 06: {@code c.*} sem {@code resumo}, mais {@code numero_apelido} e
 * {@code destino_nome}, por {@code ultima_mensagem_em} decrescente). Portado de test_painel_api.py (conversas do agente).
 */
class AgentesConversasTest extends BaseDePainel {

	private static final String JID1 = "5500000000001@s.whatsapp.net";
	private static final String JID2 = "120363000000000002@g.us";
	private static final String JID3 = "5500000000003@s.whatsapp.net";
	private static final String JID4 = "5500000000004@s.whatsapp.net";

	private long numero;

	@BeforeEach
	void numeroDasConversas() {
		numero = numero("teste", "Meu Número", 1, 1, "conectado");
	}

	private JsonNode conversas(long agente) {
		var r = obter("/api/agentes/" + agente + "/conversas", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private static List<String> jids(JsonNode lista) {
		var saida = new ArrayList<String>();
		lista.forEach(c -> saida.add(c.get("jid").asString()));
		return saida;
	}

	@Test
	void ca05_8_devolve_so_as_conversas_do_agente_filtrando_tipo_e_id() {
		long a = agente("G");
		long s = servico("S");
		jdbc.sql("UPDATE servico SET id = ? WHERE id = ?").params(a, s).update(); // mesmo id numérico
		long outro = agente("H");
		conversa(numero, JID1, "AGENTE", a, 1, "2026-10-12T09:00:00");
		conversa(numero, JID2, "AGENTE", a, 0, "2026-10-12T08:00:00");
		conversa(numero, JID3, "SERVICO", a, 1, "2026-10-12T07:00:00");
		conversa(numero, JID4, "AGENTE", outro, 1, "2026-10-12T06:00:00");
		var lista = conversas(a);
		assertThat(jids(lista)).containsExactlyInAnyOrder(JID1, JID2);
		lista.forEach(c -> assertThat(c.get("destino_nome").asString()).isEqualTo("G"));
		JsonNode pendente = null;
		for (JsonNode c : lista) {
			if (c.get("jid").asString().equals(JID2)) {
				pendente = c;
			}
		}
		assertThat(pendente).isNotNull();
		assertThat(pendente.get("autorizada").isBoolean()).isTrue();
		assertThat(pendente.get("autorizada").asBoolean()).isFalse();
		// port: test_conversas_do_agente_filtra_tipo_e_id
	}

	@Test
	void ca05_8_ordem_por_ultima_mensagem_decrescente_com_as_sem_mensagem_no_fim() {
		long a = agente("G");
		conversa(numero, JID1, "AGENTE", a, 1, "2026-10-12T08:00:00");
		conversa(numero, JID2, "AGENTE", a, 1, "2026-10-12T10:30:00");
		conversa(numero, JID3, "AGENTE", a, 1, null);
		conversa(numero, JID4, "AGENTE", a, 1, "2026-10-11T23:00:00");
		assertThat(jids(conversas(a))).containsExactly(JID2, JID1, JID4, JID3);
	}

	@Test
	void ca05_8_formato_c_estrela_sem_resumo_com_numero_apelido_e_destino_nome_e_bools() {
		long a = agente("G");
		long c = conversa(numero, JID1, "AGENTE", a, 1, "2026-10-12T09:00:00");
		jdbc.sql("UPDATE conversa SET apelido = 'Ana', responder_sempre = TRUE, limite_diario_usd = 1.5, resumo = 'texto longo', "
				+ "resumo_versao = 3, resumo_atualizado_em = '2026-10-12T08:00:00' WHERE id = ?").param(c).update();
		var item = conversas(a).get(0);
		assertThat(chaves(item)).containsExactlyInAnyOrder("id", "numero_id", "jid", "apelido", "tipo_jid", "destino_tipo",
				"destino_id", "destino_modulo", "autorizada", "responder_sempre", "contexto_desde_id", "extraido_ate_id",
				"criada_em", "ultima_mensagem_em", "limite_diario_usd", "limite_avisado_em", "janela_desde_id",
				"resumo_atualizado_em", "resumo_versao", "numero_apelido", "destino_nome");
		assertThat(item.has("resumo")).as("o texto do resumo tem rota própria").isFalse();
		assertThat(item.get("id").asLong()).isEqualTo(c);
		assertThat(item.get("numero_id").asLong()).isEqualTo(numero);
		assertThat(item.get("apelido").asString()).isEqualTo("Ana");
		assertThat(item.get("tipo_jid").asString()).isEqualTo("individual");
		assertThat(item.get("destino_tipo").asString()).isEqualTo("AGENTE");
		assertThat(item.get("destino_id").asLong()).isEqualTo(a);
		assertThat(item.get("destino_modulo").isNull()).isTrue();
		assertThat(item.get("autorizada").isBoolean()).isTrue();
		assertThat(item.get("autorizada").asBoolean()).isTrue();
		assertThat(item.get("responder_sempre").isBoolean()).isTrue();
		assertThat(item.get("responder_sempre").asBoolean()).isTrue();
		assertThat(item.get("limite_diario_usd").asDouble()).isEqualTo(1.5);
		assertThat(item.get("limite_avisado_em").isNull()).isTrue();
		assertThat(item.get("resumo_versao").asLong()).isEqualTo(3);
		assertThat(item.get("numero_apelido").asString()).isEqualTo("Meu Número");
		assertThat(item.get("destino_nome").asString()).isEqualTo("G");
		assertThat(item.get("ultima_mensagem_em").asString()).isEqualTo("2026-10-12T09:00:00");
		assertThat(item.get("contexto_desde_id").asLong()).isZero();
	}

	@Test
	void ca05_8_conversas_de_varios_numeros_voltam_cada_uma_com_o_apelido_do_seu_numero() {
		long a = agente("G");
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		conversa(numero, JID1, "AGENTE", a, 1, "2026-10-12T09:00:00");
		conversa(n2, JID1, "AGENTE", a, 1, "2026-10-12T08:00:00");
		var lista = conversas(a);
		assertThat(lista.size()).isEqualTo(2);
		assertThat(lista.get(0).get("numero_apelido").asString()).isEqualTo("Meu Número");
		assertThat(lista.get(1).get("numero_apelido").asString()).isEqualTo("Outro Número");
	}

	@Test
	void ca05_8_agente_sem_conversas_devolve_lista_vazia() {
		long a = agente("I");
		var r = obter("/api/agentes/" + a + "/conversas", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("[]");
	}

	@Test
	void ca05_8_agente_inexistente_da_404_como_o_python_e_id_fora_da_faixa_da_422() {
		espera(obter("/api/agentes/99999/conversas", tokenDoDono()), 404, "Agente não encontrado");
		assertThat(status(obter("/api/agentes/9223372036854775808/conversas", tokenDoDono()))).isEqualTo(422);
		assertThat(status(obter("/api/agentes/0/conversas", tokenDoDono()))).isEqualTo(422);
		assertThat(status(obter("/api/agentes/abc/conversas", tokenDoDono()))).isEqualTo(422);
		// port: test_conversas_do_agente_vazio_e_inexistente
	}

	// --- permissão: conversas ver, não agentes ---

	@Test
	void ca05_8_so_agentes_ver_da_403_conversas() {
		long a = agente("G");
		conversa(numero, JID1, "AGENTE", a, 1, null);
		var r = obter("/api/agentes/" + a + "/conversas", usuario("so-agentes", Map.of("agentes", "ver")));
		espera(r, 403, "conversas");
		assertThat(texto(r)).doesNotContain(JID1);
		espera(obter("/api/agentes/" + a + "/conversas", usuario("agentes-editar", Map.of("agentes", "editar"))), 403,
				"conversas");
		espera(obter("/api/agentes/" + a + "/conversas", usuario("sem-nada")), 403, "conversas");
	}

	@Test
	void ca05_8_conversas_ver_basta_mesmo_sem_a_funcao_agentes() {
		long a = agente("G");
		conversa(numero, JID1, "AGENTE", a, 1, null);
		var r = obter("/api/agentes/" + a + "/conversas", usuario("so-conversas", Map.of("conversas", "ver")));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(jids(corpo(r))).containsExactly(JID1);
		assertThat(status(obter("/api/agentes/" + a + "/conversas", usuario("conv-editar", Map.of("conversas", "editar")))))
				.isEqualTo(200);
	}

	@Test
	void ca05_8_a_permissao_vem_antes_do_404_o_dono_passa_e_sem_token_da_401() {
		espera(obter("/api/agentes/99999/conversas", usuario("so-agentes", Map.of("agentes", "ver"))), 403, "conversas");
		espera(obter("/api/agentes/99999/conversas", usuario("so-conversas", Map.of("conversas", "ver"))), 404,
				"Agente não encontrado");
		espera(obter("/api/agentes/1/conversas", null), 401, AUSENTE);
		espera(obter("/api/agentes/1/conversas", "lixo"), 401, INVALIDO);
	}

	@Test
	void ca05_8_a_leitura_nao_grava_auditoria() {
		long a = agente("G");
		conversas(a);
		assertThat(auditoriaTodas()).isEmpty();
	}
}
