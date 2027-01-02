package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.painel.AnthropicFalsa;

/**
 * CA14.9 a CA14.11 (spec 14), provedor empresa: {@code GET} e {@code PUT /numeros/{id}/config}. Portado de test_spec04_atendimento.py
 * (test_put_config_*), test_spec06_ia_respondendo.py, test_qa_spec05_horario.py, test_qa_spec05_volta1.py
 * (test_qa_v1_sem_endpoint_*), test_spec12_nuvem.py (campos ia_*), test_spec27_comandos.py e test_qa_spec27_ataques.py.
 */
class ConfigDoNumeroTest extends BaseDoPainelDoAtendimento {

	private static final List<String> CHAVES = List.of("numero_id", "modo", "agente_id", "limite_diario_usd", "agrupamento_s",
			"carencia_s", "retorno_ia_min", "horario_json", "fuso", "max_respostas_hora", "max_turnos_ia", "grupo_interno_jid",
			"alerta_sem_resposta_min", "mensagem_transferencia", "atualizado_em", "ia_instrucoes", "ia_base", "ia_modelo", "papel",
			"comandos_autorizados", "provedor", "provedor_configurado", "endpoint_configurado", "gateway_ativo", "ia_editavel_aqui");

	private String url(long n) {
		return "/numeros/" + n + "/config";
	}

	private Object coluna(long n, String c) {
		// null tanto para a coluna nula quanto para o numero sem linha (o 422 antes da gravacao nao cria a linha)
		var linhas = jdbc.sql("SELECT " + c + " FROM atendimento_config WHERE numero_id = ?").param(n).query().listOfRows();
		return linhas.isEmpty() ? null : linhas.getFirst().values().iterator().next();
	}

	// --- CA14.9 ---

	@Test
	void ca14_9_get_devolve_as_colunas_na_ordem_da_tabela_sem_o_json_e_com_os_extras() {
		config(numA, "limite_diario_usd", 1.0);
		var r = get(url(numA));
		assertThat(r.status()).isEqualTo(200);
		assertThat(chaves(r.json())).containsExactlyElementsOf(CHAVES);
		assertThat(r.corpo()).contains("\"limite_diario_usd\":1.0").contains("\"comandos_autorizados\":[]")
				.contains("\"provedor_configurado\":true").contains("\"endpoint_configurado\":true").contains("\"gateway_ativo\":false");
		assertThat(r.json().get("provedor").asString()).isEqualTo("empresa");
	}

	@Test
	void ca14_9_numero_sem_linha_ganha_a_linha_na_primeira_leitura() {
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numB).update();
		assertThat(get(url(numB)).status()).isEqualTo(200);
		assertThat(contar("atendimento_config", "numero_id = ?", numB)).isEqualTo(1);
		assertThat(get(url(numB)).json().get("max_respostas_hora").asInt()).as("CARS.4: o padrão de número novo").isEqualTo(100);
	}

	@Test
	void ca14_9_numero_inexistente_404_sem_criar_linha_e_id_invalido_422() {
		var r = get(url(9999));
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("Número não encontrado");
		assertThat(contar("atendimento_config", "numero_id = 9999")).isZero();
		for (String id : List.of("0", "-1", "abc", "1.5", "99999999999999999999999")) {
			assertThat(get("/numeros/" + id + "/config").status()).as(id).isEqualTo(422);
		}
	}

	@Test
	void ca14_9_o_get_nunca_traz_url_credencial_nem_chave() {
		var corpo = get(url(numA)).corpo();
		assertThat(corpo).doesNotContain("http://").doesNotContain(br.com.confirmia.assistente.agentes.PonteDasFalsas.anthropicChave());
	}

	// --- CA14.10 ---

	private void exige422(String corpo, String tipo, String loc, String msg) {
		var antes = tabela("atendimento_config");
		var r = put(url(numA), corpo);
		assertThat(r.status()).as(corpo + " -> " + r.corpo()).isEqualTo(422);
		assertThat(r.tipos422()).contains(tipo);
		assertThat(r.json().get("detail").get(0).get("loc").toString()).isEqualTo(loc);
		if (msg != null) {
			assertThat(r.msgs422().getFirst()).isEqualTo(msg);
		}
		assertThat(r.corpo()).as("sem eco do input").doesNotContain("\"input\"");
		assertThat(tabela("atendimento_config")).as("em todo 422 a config nao muda").isEqualTo(antes);
	}

	@Test
	void ca14_10_campo_desconhecido_extra_forbidden() {
		exige422("{\"xyz\":1}", "extra_forbidden", "[\"body\",\"xyz\"]", "Extra inputs are not permitted");
	}

	@Test
	void ca14_10_modo_e_papel_fora_da_lista() {
		exige422("{\"modo\":\"x\"}", "literal_error", "[\"body\",\"modo\"]",
				"Input should be 'desligado', 'sombra', 'ia_primeiro', 'humano_primeiro' or 'so_fora_do_horario'");
		exige422("{\"papel\":\"x\"}", "literal_error", "[\"body\",\"papel\"]", "Input should be 'atendimento' or 'comandos'");
	}

	@ParameterizedTest
	@CsvSource({"agrupamento_s,2,120", "carencia_s,0,1800", "retorno_ia_min,1,1440", "max_respostas_hora,1,500",
			"max_turnos_ia,2,50", "alerta_sem_resposta_min,1,240"})
	void ca14_10_inteiros_estritos_e_faixas_com_as_bordas(String campo, int min, int max) {
		for (String ruim : List.of("\"8\"", "1.0", "true")) {
			exige422("{\"" + campo + "\":" + ruim + "}", "int_type", "[\"body\",\"" + campo + "\"]", "Input should be a valid integer");
		}
		exige422("{\"" + campo + "\":" + (min - 1) + "}", "greater_than_equal", "[\"body\",\"" + campo + "\"]",
				"Input should be greater than or equal to " + min);
		exige422("{\"" + campo + "\":" + (max + 1) + "}", "less_than_equal", "[\"body\",\"" + campo + "\"]",
				"Input should be less than or equal to " + max);
		assertThat(put(url(numA), "{\"" + campo + "\":" + min + "}").status()).isEqualTo(200);
		assertThat(put(url(numA), "{\"" + campo + "\":" + max + "}").status()).isEqualTo(200);
	}

	@Test
	void ca14_10_horario_json_que_nao_e_objeto_dict_type_e_fuso_acima_de_64() {
		exige422("{\"horario_json\":[1]}", "dict_type", "[\"body\",\"horario_json\"]", "Input should be a valid dictionary");
		exige422("{\"fuso\":\"" + "x".repeat(65) + "\"}", "string_too_long", "[\"body\",\"fuso\"]", null);
	}

	@Test
	void ca14_10_mensagem_de_transferencia_strip_de_1_a_500() {
		exige422("{\"mensagem_transferencia\":\"   \"}", "string_too_short", "[\"body\",\"mensagem_transferencia\"]", null);
		exige422("{\"mensagem_transferencia\":\"" + "m".repeat(501) + "\"}", "string_too_long", "[\"body\",\"mensagem_transferencia\"]", null);
		assertThat(put(url(numA), "{\"mensagem_transferencia\":\"  oi  \"}").json().get("mensagem_transferencia").asString())
				.isEqualTo("oi");
	}

	@Test
	void ca14_10_grupo_interno_padrao_e_tamanho_sem_chamar_a_evolution() {
		exige422("{\"grupo_interno_jid\":\"123@s.whatsapp.net\"}", "string_pattern_mismatch", "[\"body\",\"grupo_interno_jid\"]", null);
		exige422("{\"grupo_interno_jid\":\"" + "1".repeat(100) + "@g.us\"}", "string_too_long", "[\"body\",\"grupo_interno_jid\"]", null);
		assertThat(evo.chamadas("grupos")).isEmpty();
	}

	@Test
	void ca14_10_ia_instrucoes_4000_ia_base_30000_e_modelo_de_1_a_100() {
		assertThat(put(url(numA), "{\"ia_instrucoes\":\"" + EMOJI.repeat(4000) + "\"}").status()).isEqualTo(200);
		exige422("{\"ia_instrucoes\":\"" + EMOJI.repeat(4001) + "\"}", "string_too_long", "[\"body\",\"ia_instrucoes\"]", null);
		assertThat(put(url(numA), "{\"ia_base\":\"" + EMOJI.repeat(30000) + "\"}").status()).isEqualTo(200);
		exige422("{\"ia_base\":\"" + EMOJI.repeat(30001) + "\"}", "string_too_long", "[\"body\",\"ia_base\"]", null);
		exige422("{\"ia_modelo\":\"  \"}", "string_too_short", "[\"body\",\"ia_modelo\"]", null);
		exige422("{\"ia_modelo\":\"" + "m".repeat(101) + "\"}", "string_too_long", "[\"body\",\"ia_modelo\"]", null);
	}

	@Test
	void ca14_10_surrogate_escapado_nos_campos_de_texto_da_string_unicode() {
		for (String campo : List.of("ia_instrucoes", "ia_base", "mensagem_transferencia")) {
			exige422("{\"" + campo + "\":\"a\\ud83db\"}", "string_unicode", "[\"body\",\"" + campo + "\"]", null);
		}
	}

	@Test
	void ca14_10_comandos_autorizados_mais_de_200_itens_e_item_acima_de_40() {
		var itens = new ArrayList<String>();
		for (int i = 0; i < 201; i++) {
			itens.add("\"5542999990001\"");
		}
		exige422("{\"comandos_autorizados\":[" + String.join(",", itens) + "]}", "too_long", "[\"body\",\"comandos_autorizados\"]",
				"List should have at most 200 items after validation, not 201");
		exige422("{\"comandos_autorizados\":[\"" + "1".repeat(41) + "\"]}", "string_too_long", "[\"body\",\"comandos_autorizados\",0]", null);
	}

	@ParameterizedTest
	@ValueSource(strings = {"NaN", "Infinity", "-1", "-0.5", "\"1\"", "true"})
	void ca14_10_limite_diario_usd_pelo_leitor_estrito_da_06(String valor) {
		var antes = tabela("atendimento_config");
		assertThat(put(url(numA), "{\"limite_diario_usd\":" + valor + "}").status()).isEqualTo(422);
		assertThat(tabela("atendimento_config")).isEqualTo(antes);
	}

	@Test
	void ca14_10_corpo_que_nao_e_objeto_422_e_os_erros_saem_na_ordem_dos_campos_com_extra_por_ultimo() {
		for (String c : List.of("[]", "\"x\"", "1", "null", "")) {
			assertThat(put(url(numA), c).status()).as(c).isEqualTo(422);
		}
		var r = put(url(numA), "{\"xyz\":1,\"comandos_autorizados\":\"a\",\"papel\":\"z\",\"grupo_interno_jid\":\"x\",\"carencia_s\":-1,"
				+ "\"fuso\":\"" + "x".repeat(65) + "\",\"horario_json\":5,\"agrupamento_s\":\"8\",\"modo\":\"q\"}");
		var locs = new ArrayList<String>();
		r.json().get("detail").forEach(e -> locs.add(e.get("loc").get(1).asString()));
		assertThat(locs).containsExactly("modo", "agrupamento_s", "horario_json", "fuso", "carencia_s", "grupo_interno_jid", "papel",
				"comandos_autorizados", "xyz");
	}

	@Test
	void ca14_10_so_os_campos_enviados_mudam_e_o_limite_novo_vale_so_para_conversas_futuras() {
		// CA04.4 / port: test_put_config_*
		config(numA, "agrupamento_s", 11, "limite_diario_usd", 1.0);
		long antiga = conversaDoAtendimento(numA, CLI, "ia", "A");
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 1.0 WHERE id = ?").param(antiga).update();
		var r = put(url(numA), "{\"limite_diario_usd\":3.5}");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().get("agrupamento_s").asInt()).isEqualTo(11);
		assertThat(r.json().get("limite_diario_usd").asDouble()).isEqualTo(3.5);
		assertThat(conversaDe(antiga).get("limite_diario_usd")).isEqualTo(1.0);
		assertThat(put(url(numA), "{\"limite_diario_usd\":null}").json().get("limite_diario_usd").isNull()).isTrue();
	}

	// --- CA14.11: regras do handler ---

	@Test
	void ca14_11_modo_real_sem_provedor_422_endpoint_da_empresa_e_os_outros_campos_nao_gravam() {
		// port: test_qa_v1_sem_endpoint_*
		empresa.configurado = false;
		var r = put(url(numA), "{\"modo\":\"sombra\",\"agrupamento_s\":50}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("endpoint da empresa não configurado");
		assertThat(coluna(numA, "agrupamento_s")).isNotEqualTo(50);
		assertThat(put(url(numA), "{\"modo\":\"desligado\",\"agrupamento_s\":50}").status()).as("desligado sempre passa").isEqualTo(200);
		for (String modo : List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario")) {
			assertThat(put(url(numA), "{\"modo\":\"" + modo + "\"}").detail()).isEqualTo("endpoint da empresa não configurado");
		}
	}

	@Test
	void ca14_11_ia_instrucoes_e_ia_base_vazios_depois_do_strip_viram_null() {
		put(url(numA), "{\"ia_instrucoes\":\"  oi  \",\"ia_base\":\"base\"}");
		assertThat(coluna(numA, "ia_instrucoes")).isEqualTo("oi");
		var r = put(url(numA), "{\"ia_instrucoes\":\"   \",\"ia_base\":\"\"}");
		assertThat(r.json().get("ia_instrucoes").isNull()).isTrue();
		assertThat(r.json().get("ia_base").isNull()).isTrue();
	}

	@Test
	void cau5_14_2_na_instalacao_sem_o_configurar_a_ia_a_rota_segue_gravando_instrucoes_e_base() {
		// Sem o painel do cliente (a instalação, ou a chave desligada) esta rota é o único jeito de editar: grava como antes e o GET diz que é editável aqui
		assertThat(get(url(numA)).json().get("ia_editavel_aqui").asBoolean()).isTrue();
		var r = put(url(numA), "{\"ia_instrucoes\":\"Fale com carinho\",\"ia_base\":\"## Serviços e preços\\nLimpeza\"}");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().get("ia_editavel_aqui").asBoolean()).isTrue();
		assertThat(coluna(numA, "ia_instrucoes")).isEqualTo("Fale com carinho");
	}

	@Test
	void ca14_11_ia_modelo_na_empresa_so_da_reserva_sem_pedido_a_anthropic_e_null_volta_ao_padrao() {
		// A falsa é compartilhada na JVM: pedidos de testes anteriores (ex.: ConfigNaNuvemTest) ficam nela. Conta só os desta ação.
		int antes = AnthropicFalsa.compartilhada().pedidos().size();
		var r = put(url(numA), "{\"ia_modelo\":\"modelo-que-nao-existe\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("modelo de IA desconhecido: escolha um da lista");
		assertThat(put(url(numA), "{\"ia_modelo\":\"claude-sonnet-5\"}").status()).isEqualTo(200);
		assertThat(put(url(numA), "{\"ia_modelo\":null}").json().get("ia_modelo").isNull()).isTrue();
		var depois = AnthropicFalsa.compartilhada().pedidos();
		assertThat(depois.subList(Math.min(antes, depois.size()), depois.size())).as("empresa: nenhum pedido de modelos durante a ação").isEmpty();
	}

	@Test
	void ca14_11_horario_e_fuso_pelo_horario_comercial_gravados_normalizados() {
		var ruim = put(url(numA), "{\"fuso\":\"Marte/X\"}");
		assertThat(ruim.status()).isEqualTo(422);
		assertThat(ruim.detail()).isEqualTo("fuso desconhecido: Marte/X");
		assertThat(put(url(numA), "{\"horario_json\":{\"seg\":[[\"08:00\",\"12:00\"]]}}").status()).isEqualTo(200);
		assertThat(coluna(numA, "horario_json")).isEqualTo("{\"seg\": [[\"08:00\", \"12:00\"]]}");
		assertThat(put(url(numA), "{\"horario_json\":{\"seg\":[[\"12:00\",\"08:00\"]]}}").status()).isEqualTo(422);
		assertThat(put(url(numA), "{\"horario_json\":{\"xyz\":[]}}").status()).isEqualTo(422);
		assertThat(put(url(numA), "{\"fuso\":\"  America/Sao_Paulo  \"}").json().get("fuso").asString()).isEqualTo("America/Sao_Paulo");
	}

	@Test
	void ca14_11_autorizados_normalizados_sem_repetidos_na_ordem_e_gravados_como_json_dumps() {
		var r = put(url(numA), "{\"comandos_autorizados\":[\" 5542999990001 \",\"5542999990002\",\"5542999990001\"]}");
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("comandos_autorizados").size()).isEqualTo(2);
		assertThat(coluna(numA, "comandos_autorizados_json").toString()).startsWith("[\"").contains("\", \"");
	}

	@Test
	void ca14_11_telefone_invalido_422_com_a_posicao_e_mais_de_100_distintos_422() {
		var r = put(url(numA), "{\"comandos_autorizados\":[\"5542999990001\",\"abc\"]}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("o telefone autorizado 2 é inválido");
		var itens = new ArrayList<String>();
		for (int i = 0; i < 101; i++) {
			itens.add("\"55429999%05d\"".formatted(i));
		}
		var muitos = put(url(numA), "{\"comandos_autorizados\":[" + String.join(",", itens) + "]}");
		assertThat(muitos.status()).isEqualTo(422);
		assertThat(muitos.detail()).isEqualTo("no máximo 100 telefones autorizados");
	}

	@Test
	void ca14_11_papel_comandos_com_modo_diferente_de_desligado_422_e_outro_comandos_409() {
		config(numA, "modo", "sombra");
		var r = put(url(numA), "{\"papel\":\"comandos\"}");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("para virar número de comandos, o número precisa estar no modo desligado");
		config(numA, "modo", "desligado");
		assertThat(put(url(numA), "{\"papel\":\"comandos\"}").status()).isEqualTo(200);
		var ja = put(url(numB), "{\"papel\":\"comandos\"}");
		assertThat(ja.status()).isEqualTo(409);
		assertThat(ja.detail()).isEqualTo("já existe um número de comandos: volte aquele para atendimento antes");
		var modo = put(url(numA), "{\"modo\":\"sombra\"}");
		assertThat(modo.status()).isEqualTo(422);
		assertThat(modo.detail()).isEqualTo("o número de comandos fica sempre no modo desligado");
	}

	@Test
	void ca14_11_virar_de_comandos_com_cliente_aguardando_409() {
		// o numero de atendimento com cliente aguardando nao vira comandos
		long c = conversaDoAtendimento(numA, CLI, "humano", "A");
		aguardando(c, "2026-10-12T09:00:00", "x", 0);
		var r = put(url(numA), "{\"papel\":\"comandos\"}");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("há cliente aguardando atendente neste número: atenda antes de mudar o papel");
	}

	@Test
	void ca14_11_dois_puts_simultaneos_levando_numeros_diferentes_a_comandos_um_200_e_um_409() {
		var tarefas = new ArrayList<Callable<Resp>>();
		tarefas.add(() -> put(url(numA), "{\"papel\":\"comandos\"}"));
		tarefas.add(() -> put(url(numB), "{\"papel\":\"comandos\"}"));
		var rs = emParalelo(tarefas);
		assertThat(rs.stream().map(Resp::status)).containsExactlyInAnyOrder(200, 409);
		assertThat(rs.stream().filter(r -> r.status() == 409).findFirst().get().detail())
				.isEqualTo("já existe um número de comandos: volte aquele para atendimento antes");
		assertThat(contar("atendimento_config", "papel = 'comandos'")).isEqualTo(1);
	}

	// --- grupo interno (CA14.11.7) ---

	@Test
	void ca14_11_grupo_da_lista_grava_fora_da_lista_422_e_o_mesmo_de_antes_nao_consulta_a_evolution() {
		evo.corpoDosGrupos("[{\"id\":\"" + GRUPO_A + "\",\"subject\":\"Equipe\"}]");
		assertThat(put(url(numA), "{\"grupo_interno_jid\":\"" + GRUPO_A + "\"}").status()).isEqualTo(200);
		assertThat(evo.chamadas("grupos")).hasSize(1);
		var fora = put(url(numA), "{\"grupo_interno_jid\":\"" + GRUPO_B + "\"}");
		assertThat(fora.status()).isEqualTo(422);
		assertThat(fora.detail()).isEqualTo("grupo interno não está entre os grupos do WhatsApp deste número");
		assertThat(coluna(numA, "grupo_interno_jid")).isEqualTo(GRUPO_A);
		int antes = evo.chamadas("grupos").size();
		assertThat(put(url(numA), "{\"grupo_interno_jid\":\"" + GRUPO_A + "\",\"agrupamento_s\":9}").status()).isEqualTo(200);
		assertThat(evo.chamadas("grupos")).hasSize(antes);
		assertThat(put(url(numA), "{\"grupo_interno_jid\":null}").json().get("grupo_interno_jid").isNull()).isTrue();
		assertThat(evo.chamadas("grupos")).hasSize(antes);
	}

	@Test
	void ca14_11_evolution_com_falha_502_ok_false_erro_codigo_e_outro_perfil_409() {
		evo.falhar("grupos", "500");
		var r = put(url(numA), "{\"grupo_interno_jid\":\"" + GRUPO_A + "\"}");
		assertThat(r.status()).isEqualTo(502);
		assertThat(r.corpo()).isEqualTo("{\"ok\":false,\"erro\":\"evolution_indisponivel\"}");
		assertThat(coluna(numA, "grupo_interno_jid")).isNull();
		jdbc.sql("UPDATE numero SET instancia = 'principal-pessoal' WHERE id = ?").param(numA).update();
		var outro = put(url(numA), "{\"grupo_interno_jid\":\"" + GRUPO_A + "\"}");
		assertThat(outro.status()).isEqualTo(409);
		assertThat(outro.detail()).isEqualTo("A conexão deste número é do outro perfil: esta instalação não a opera");
	}

	@Test
	void ca14_11_o_put_nunca_devolve_url_credencial_nem_chave_da_anthropic() {
		var r = put(url(numA), "{\"agrupamento_s\":9}");
		assertThat(r.corpo()).doesNotContain("SEGREDO-SENTINELA").doesNotContain(br.com.confirmia.assistente.agentes.PonteDasFalsas.anthropicChave())
				.doesNotContain("127.0.0.1");
	}

	@Test
	void ca14_11_404_do_numero_vem_depois_do_422_e_antes_das_regras() {
		assertThat(put(url(9999), "{\"agrupamento_s\":9}").detail()).isEqualTo("Número não encontrado");
		assertThat(put(url(9999), "{\"agrupamento_s\":1}").status()).isEqualTo(422);
		assertThat(contar("atendimento_config", "numero_id = 9999")).isZero();
	}
}
