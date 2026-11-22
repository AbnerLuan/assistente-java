package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA14.15: {@code GET /numeros/{id}/grupos} (e o parser {@code _grupos_de} de {@code ClienteEvolution.listarGrupos}), sempre contra a
 * EvolutionFalsa com roteiro de {@code fetchAllGroups} (D14). Portado de test_spec07_transferencia_alertas.py (grupos).
 */
class GruposDoNumeroTest extends BaseDoPainelDoAtendimento {

	private static final String G1 = "120363000000000021@g.us";
	private static final String G2 = "120363000000000022-1600000000@g.us";

	private Resp grupos(long n) {
		return get("/numeros/" + n + "/grupos");
	}

	@Test
	void ca14_15_lista_crua_ordenada_por_nome_casefold_e_jid_e_o_pedido_leva_apikey_e_get_participants_false() {
		evo.corpoDosGrupos("[{\"id\":\"" + G1 + "\",\"subject\":\"Zeta\"},{\"id\":\"" + G2 + "\",\"subject\":\"alfa\"}]");
		var r = grupos(numA);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("[{\"jid\":\"" + G2 + "\",\"nome\":\"alfa\"},{\"jid\":\"" + G1 + "\",\"nome\":\"Zeta\"}]");
		var p = evo.chamadas("grupos").getFirst();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo("/group/fetchAllGroups/atend-a");
		assertThat(p.consulta()).contains("getParticipants=false");
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"groups\":[{\"id\":\"120363000000000021@g.us\",\"subject\":\"A\"}]}",
			"{\"data\":[{\"id\":\"120363000000000021@g.us\",\"subject\":\"A\"}]}",
			"{\"response\":[{\"id\":\"120363000000000021@g.us\",\"subject\":\"A\"}]}",
			"[{\"remoteJid\":\" 120363000000000021@g.us \",\"subject\":\"A\"}]",
			"[{\"id\":\"120363000000000021@g.us\",\"name\":\"A\"}]",
			"[{\"id\":\"120363000000000021@g.us\",\"subject\":\"  A  \"}]" })
	void ca14_15_formatos_aceitos_a_lista_dentro_de_groups_data_response_jid_de_remotejid_e_nome_de_name(String corpo) {
		evo.corpoDosGrupos(corpo);
		assertThat(grupos(numA).corpo()).isEqualTo("[{\"jid\":\"" + G1 + "\",\"nome\":\"A\"}]");
	}

	@Test
	void ca14_15_item_sem_jid_de_grupo_ou_que_nao_e_objeto_e_ignorado_e_sem_nome_vale_o_jid() {
		evo.corpoDosGrupos("[1,\"x\",null,[],{\"id\":\"5542999990001@s.whatsapp.net\",\"subject\":\"Contato\"},{\"subject\":\"sem id\"},"
				+ "{\"id\":\"" + G1 + "\"},{\"id\":5,\"remoteJid\":\"" + G2 + "\",\"subject\":7}]");
		assertThat(grupos(numA).corpo()).isEqualTo("[{\"jid\":\"" + G1 + "\",\"nome\":\"" + G1 + "\"},{\"jid\":\"" + G2 + "\",\"nome\":\"" + G2
				+ "\"}]");
	}

	@Test
	void ca14_15_nome_junta_espacos_corta_em_100_pontos_de_codigo_e_jid_repetido_fica_com_o_ultimo() {
		evo.corpoDosGrupos("[{\"id\":\"" + G1 + "\",\"subject\":\"a   b\\n c\"},{\"id\":\"" + G2 + "\",\"subject\":\"" + "😀".repeat(120)
				+ "\"},{\"id\":\"" + G1 + "\",\"subject\":\"Ultimo\"}]");
		var json = grupos(numA).json();
		assertThat(json.size()).isEqualTo(2);
		for (var g : json) {
			if (g.get("jid").asString().equals(G2)) {
				assertThat(g.get("nome").asString().codePointCount(0, g.get("nome").asString().length())).isEqualTo(100);
			}
			else {
				assertThat(g.get("nome").asString()).isEqualTo("Ultimo");
			}
		}
	}

	@Test
	void ca14_15_lista_vazia_da_colchetes() {
		evo.corpoDosGrupos("[]");
		assertThat(grupos(numA).corpo()).isEqualTo("[]");
	}

	@ParameterizedTest
	@CsvSource({ "404,instancia_inexistente_na_evolution", "licenca,evolution_licenca", "500,evolution_indisponivel",
			"403,evolution_indisponivel", "nao_json,evolution_indisponivel", "vazio,evolution_indisponivel",
			"derrubar,evolution_indisponivel", "recusada,evolution_indisponivel" })
	void ca14_15_falhas_da_evolution_viram_502_com_o_codigo(String modo, String codigo) {
		evo.falhar("grupos", modo.equals("recusada") ? "derrubar" : modo);
		var r = grupos(numA);
		assertThat(r.status()).isEqualTo(502);
		assertThat(r.corpo()).isEqualTo("{\"ok\":false,\"erro\":\"" + codigo + "\"}");
		assertThat(r.corpo()).doesNotContain(EvolutionFalsa.CHAVE);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "{\"x\":1}", "{\"groups\":\"x\"}", "5", "\"texto\"", "null" })
	void ca14_15_formato_inesperado_502_evolution_indisponivel_com_o_log_de_erro(String corpo) {
		evo.corpoDosGrupos(corpo);
		var r = grupos(numA);
		assertThat(r.status()).isEqualTo(502);
		assertThat(r.corpo()).contains("evolution_indisponivel");
		assertThat(log.tem("ERROR", "A Evolution devolveu um formato inesperado em GET /group/fetchAllGroups/atend-a")).isTrue();
	}

	@Test
	void ca14_15_numero_inexistente_404_e_outro_perfil_409_sem_pedido_a_evolution() {
		assertThat(grupos(9999).status()).isEqualTo(404);
		jdbc.sql("UPDATE numero SET instancia = 'principal-pessoal' WHERE id = ?").param(numA).update();
		var r = grupos(numA);
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("A conexão deste número é do outro perfil: esta instalação não a opera");
		assertThat(evo.chamadas("grupos")).isEmpty();
		// numeros.do_perfil registra log.error (numeros.py:54)
		assertThat(log.tem("ERROR", "listar os grupos")).isTrue();
	}

	@Test
	void ca14_15_unitario_listar_grupos_do_cliente_evolution_parseia_como_o_python() {
		// A interface esperada: ClienteEvolution.gruposDe(JsonNode) devolve a lista ou null (o _grupos_de do Python)
		var no = JSON.readTree("{\"groups\":[1]}");
		assertThat(br.com.confirmia.assistente.numeros.evolution.ClienteEvolution.gruposDe(no)).hasSize(1);
		assertThat(br.com.confirmia.assistente.numeros.evolution.ClienteEvolution.gruposDe(JSON.readTree("{\"x\":[1]}"))).isNull();
		assertThat(br.com.confirmia.assistente.numeros.evolution.ClienteEvolution.gruposDe(JSON.readTree("[1,2]"))).hasSize(2);
		assertThat(br.com.confirmia.assistente.numeros.evolution.ClienteEvolution.gruposDe(JSON.readTree("5"))).isNull();
	}
}
