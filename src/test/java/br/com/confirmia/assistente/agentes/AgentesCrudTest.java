package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.painel.BaseDePainel;
import tools.jackson.databind.JsonNode;

/**
 * CA05.5: o CRUD de agentes no PESSOAL. Criar dá 201; listar, ver, editar e excluir (204) respondem com o formato do
 * Python ({@code agente_saida}: sem {@code ferramentas_json}, com {@code ferramentas} filtradas e {@code ativo} bool).
 * Valem as regras do {@code AgenteIn} (strip, limites, padrões, ferramenta desconhecida 422 com a mensagem do
 * {@code repr}, duplicadas removidas), o 404 e o 409 de nome. Portado de test_api.py (agentes), test_painel_api.py
 * (nome acima de 100, strip) e test_volta6.py (surrogate).
 */
class AgentesCrudTest extends BaseDePainel {

	private static final String EXISTEM = "Existem: ['web_search', 'lembretes', 'historico', 'central']";
	private static final String SURROGATE = "texto com caractere inválido (surrogate)";
	private static final String STRING_UNICODE = "Input should be a valid string, unable to parse raw data as a unicode string";
	private static final String AGENTE_NAO_ENCONTRADO = "Agente não encontrado";
	private static final String NOME_REPETIDO = "Já existe um agente com esse nome";

	private MvcResult criar(Map<String, ?> corpo) {
		return post("/api/agentes", tokenDoDono(), corpo);
	}

	private MvcResult criarCru(String json) {
		return json("POST", "/api/agentes", tokenDoDono(), json);
	}

	private MvcResult editar(long id, Map<String, ?> corpo) {
		return put("/api/agentes/" + id, tokenDoDono(), corpo);
	}

	private static Map<String, Object> corpo(String nome) {
		return mapa("nome", nome, "system_prompt", "Você vende.");
	}

	private static Map<String, Object> com(Map<String, Object> base, Object... pares) {
		var m = new java.util.LinkedHashMap<>(base);
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	// --- criar ---

	@Test
	void ca05_5_criar_devolve_201_com_o_formato_do_python() {
		var r = criar(mapa("nome", "Agente Teste", "system_prompt", "Você ajuda.", "ferramentas", List.of("lembretes"),
				"modelo", "claude-opus-5", "ativo", false));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var a = corpo(r);
		assertThat(chaves(a)).containsExactlyInAnyOrder("id", "nome", "system_prompt", "modelo", "ativo", "criado_em",
				"atualizado_em", "ferramentas");
		assertThat(a.get("nome").asString()).isEqualTo("Agente Teste");
		assertThat(a.get("system_prompt").asString()).isEqualTo("Você ajuda.");
		assertThat(a.get("modelo").asString()).isEqualTo("claude-opus-5");
		assertThat(a.get("ativo").isBoolean()).isTrue();
		assertThat(a.get("ativo").asBoolean()).isFalse();
		assertThat(textos(a.get("ferramentas"))).containsExactly("lembretes");
		assertThat(a.get("criado_em").asString()).isEqualTo(agoraLocal());
		assertThat(a.get("atualizado_em").asString()).isEqualTo(agoraLocal());
		var linha = linhaDoAgente(a.get("id").asLong());
		assertThat(linha).containsEntry("nome", "Agente Teste").containsEntry("ativo", 0L)
				.containsEntry("ferramentas_json", "[\"lembretes\"]");
		assertThat(a.has("ferramentas_json")).isFalse();
		// port: test_crud_agente
	}

	@Test
	void ca05_5_padroes_modelo_claude_sonnet_5_ferramentas_vazias_e_ativo_true() {
		var a = corpo(criar(corpo("Agente Teste")));
		assertThat(a.get("modelo").asString()).isEqualTo("claude-sonnet-5");
		assertThat(a.get("ferramentas").isArray()).isTrue();
		assertThat(a.get("ferramentas").size()).isZero();
		assertThat(a.get("ativo").asBoolean()).isTrue();
		assertThat(linhaDoAgente(a.get("id").asLong())).containsEntry("ferramentas_json", "[]").containsEntry("ativo", 1L);
	}

	@Test
	void ca05_5_ferramentas_duplicadas_saem_mantendo_a_ordem_da_primeira_e_o_json_e_o_do_python() {
		var r = criar(com(corpo("Agente Teste"), "ferramentas", List.of("historico", "lembretes", "historico", "lembretes",
				"web_search")));
		assertThat(status(r)).isEqualTo(201);
		assertThat(textos(corpo(r).get("ferramentas"))).containsExactly("historico", "lembretes", "web_search");
		assertThat(linhaDoAgente(inteiro(r, "id"))).containsEntry("ferramentas_json",
				"[\"historico\", \"lembretes\", \"web_search\"]");
		// port: test_agente_ferramentas_duplicadas_deduplicadas
	}

	@Test
	void ca05_5_nome_e_prompt_perdem_os_espacos_das_pontas_inclusive_unicode() {
		var a = corpo(criar(mapa("nome", "  \u00a0Vendas\u3000 ", "system_prompt", "\n\t prompt com  miolo \u00a0")));
		assertThat(a.get("nome").asString()).isEqualTo("Vendas");
		assertThat(a.get("system_prompt").asString()).isEqualTo("prompt com  miolo");
	}

	@Test
	void ca05_5_nome_de_100_caracteres_passa_e_de_101_da_422_string_too_long() {
		assertThat(status(criar(corpo("n".repeat(100))))).isEqualTo(201);
		espera422(criar(corpo("m".repeat(101))), "string_too_long", "String should have at most 100 characters", "body", "nome");
		assertThat(contarAgentes()).isEqualTo(1);
		// port: test_nome_acima_de_100_e_422_em_agente_e_servico
	}

	@Test
	void ca05_5_o_limite_do_nome_conta_pontos_de_codigo_e_o_strip_vem_antes() {
		String emoji = "\uD83C\uDF89";
		assertThat(status(criar(corpo(emoji.repeat(100))))).isEqualTo(201);
		espera422(criar(corpo(emoji.repeat(101))), "string_too_long", "String should have at most 100 characters", "body", "nome");
		var r = criar(corpo("  " + "n".repeat(100) + "  "));
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("n".repeat(100));
		espera422(criar(corpo("x".repeat(10_000))), "string_too_long", "String should have at most 100 characters", "body",
				"nome");
		// port: test_nome_com_100_mais_espacos_em_volta_passa
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "   ", "\u00a0", "\t\n", "\u3000\u3000"})
	void ca05_5_nome_vazio_ou_so_espacos_da_422_string_too_short(String nome) {
		espera422(criar(corpo(nome)), "string_too_short", "String should have at least 1 character", "body", "nome");
		espera422(criar(mapa("nome", "ok", "system_prompt", nome)), "string_too_short", "String should have at least 1 character",
				"body", "system_prompt");
		assertThat(contarAgentes()).isZero();
	}

	@Test
	void ca05_5_campos_faltando_ou_nulos_ou_de_tipo_errado_dao_o_422_do_pydantic() {
		assertThat(erros(criarCru("{}"))).containsExactly(erro("missing", "Field required", "body", "nome"),
				erro("missing", "Field required", "body", "system_prompt"));
		espera422(criar(mapa("nome", null, "system_prompt", "x")), "string_type", "Input should be a valid string", "body",
				"nome");
		espera422(criar(mapa("nome", 5, "system_prompt", "x")), "string_type", "Input should be a valid string", "body", "nome");
		espera422(criar(mapa("nome", "x", "system_prompt", List.of("a"))), "string_type", "Input should be a valid string",
				"body", "system_prompt");
		espera422(criar(com(corpo("x"), "modelo", 3)), "string_type", "Input should be a valid string", "body", "modelo");
		espera422(criar(com(corpo("x"), "modelo", null)), "string_type", "Input should be a valid string", "body", "modelo");
		espera422(criar(com(corpo("x"), "ferramentas", "lembretes")), "list_type", "Input should be a valid list", "body",
				"ferramentas");
		espera422(criar(com(corpo("x"), "ferramentas", List.of(1))), "string_type", "Input should be a valid string", "body",
				"ferramentas", 0);
		espera422(criar(com(corpo("x"), "ativo", "talvez")), "bool_type", "Input should be a valid boolean", "body", "ativo");
		espera422(criar(com(corpo("x"), "ativo", 7)), "bool_type", "Input should be a valid boolean", "body", "ativo");
		assertThat(contarAgentes()).isZero();
		// port: test_agente_invalido_422
	}

	@Test
	void ca05_5_ativo_so_aceita_true_ou_false_do_json() {
		// FI-1, regra 1: texto e número não viram booleano
		for (Object ativo : List.of("false", "yes", 0, 1)) {
			espera422(criar(com(corpo("A1"), "ativo", ativo)), "bool_type", "Input should be a valid boolean", "body", "ativo");
		}
		assertThat(corpo(criar(com(corpo("A3"), "ativo", true))).get("ativo").asBoolean()).isTrue();
		assertThat(corpo(criar(com(corpo("A2"), "ativo", false))).get("ativo").asBoolean()).isFalse();
		assertThat(contarAgentes()).isEqualTo(2);
	}

	@Test
	void ca05_5_corpo_que_nao_e_objeto_da_422_e_campo_extra_e_ignorado() {
		assertThat(status(criarCru("[]"))).isEqualTo(422);
		assertThat(status(criarCru("\"texto\""))).isEqualTo(422);
		assertThat(status(criarCru("null"))).isEqualTo(422);
		var r = criar(com(corpo("Com extras"), "id", 99, "criado_em", "x", "foo", 1));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("id").asLong()).isNotEqualTo(99);
		assertThat(corpo(r).get("criado_em").asString()).isEqualTo(agoraLocal());
		assertThat(chaves(corpo(r))).doesNotContain("foo");
	}

	@Test
	void ca05_5_ferramenta_desconhecida_da_422_com_a_lista_no_repr_e_a_ordem_do_perfil() {
		var r = criar(com(corpo("x"), "ferramentas", List.of("rm_rf")));
		espera(r, 422, "Ferramentas desconhecidas: ['rm_rf']. " + EXISTEM);
		r = criar(com(corpo("x"), "ferramentas", List.of("lembretes", "it's", "rm_rf", "it's", "a\\b", "ção")));
		espera(r, 422, "Ferramentas desconhecidas: [\"it's\", 'rm_rf', \"it's\", 'a\\\\b', 'ção']. " + EXISTEM);
		assertThat(contarAgentes()).isZero();
	}

	@Test
	void ca05_5_ferramentas_do_pessoal_sao_aceitas_inclusive_central() {
		var r = criar(com(corpo("x"), "ferramentas", List.of("web_search", "lembretes", "historico", "central")));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(textos(corpo(r).get("ferramentas"))).containsExactly("web_search", "lembretes", "historico", "central");
	}

	@Test
	void ca05_5_nome_duplicado_da_409_e_nada_e_gravado() {
		long id = agente("Assistente pessoal");
		espera(criar(corpo("Assistente pessoal")), 409, NOME_REPETIDO);
		assertThat(contarAgentes()).isEqualTo(1);
		var outro = corpo(criar(corpo("Outro")));
		espera(editar(outro.get("id").asLong(), corpo("Assistente pessoal")), 409, NOME_REPETIDO);
		assertThat(linhaDoAgente(outro.get("id").asLong())).containsEntry("nome", "Outro");
		assertThat(linhaDoAgente(id)).containsEntry("nome", "Assistente pessoal");
		// port: test_agente_nome_duplicado_409
	}

	@Test
	void ca05_5_a_unicidade_do_nome_e_exata_do_banco_caixa_diferente_e_outro_nome() {
		assertThat(status(criar(corpo("Vendas")))).isEqualTo(201);
		assertThat(status(criar(corpo("vendas")))).isEqualTo(201);
		espera(criar(corpo("Vendas")), 409, NOME_REPETIDO);
	}

	@Test
	void ca05_5_duas_criacoes_simultaneas_do_mesmo_nome_dao_um_201_e_um_409_nunca_500() throws Exception {
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 6; i++) {
			tarefas.add(() -> criar(corpo("Concorrente")));
		}
		var respostas = emParalelo(tarefas);
		var codigos = respostas.stream().map(r -> status(r)).sorted().toList();
		assertThat(codigos).containsExactly(201, 409, 409, 409, 409, 409);
		assertThat(contarAgentes()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = {"nome", "prompt", "modelo"})
	void ca05_5_nul_em_campo_de_texto_da_422_e_nao_grava_no_post_e_no_put(String campo) {
		String v = "Agente 🤖 ção مرحبا " + (char) 0;
		var corpo = new java.util.LinkedHashMap<String, Object>(mapa("nome", "ok", "system_prompt", "p"));
		corpo.put(switch (campo) {
			case "nome" -> "nome";
			case "prompt" -> "system_prompt";
			default -> "modelo";
		}, v);
		espera(post("/api/agentes", tokenDoDono(), corpo), 422, "texto com caractere inválido (NUL)");
		assertThat(contarAgentes()).isZero();
		long id = agente("Existente");
		espera(put("/api/agentes/" + id, tokenDoDono(), corpo), 422, "texto com caractere inválido (NUL)");
		assertThat(linhaDoAgente(id).get("nome")).isEqualTo("Existente");
	}

	@Test
	void ca05_5_unicode_nul_e_prompt_enorme_voltam_iguais() {
		// o NUL saiu: o PostgreSQL não grava NUL em texto (pendência da F1c); o resto do unicode volta igual
		String nome = "Agente \uD83E\uDD16 ção مرحبا";
		var r = criar(mapa("nome", nome, "system_prompt", "p".repeat(500_000)));
		assertThat(status(r)).isEqualTo(201);
		var got = corpo(obter("/api/agentes/" + inteiro(r, "id"), tokenDoDono()));
		assertThat(got.get("nome").asString()).isEqualTo(nome);
		assertThat(got.get("system_prompt").asString()).hasSize(500_000);
		// port: test_agente_unicode_e_prompt_enorme
	}

	@ParameterizedTest
	@ValueSource(strings = {"nome", "prompt", "modelo"})
	void ca05_5_surrogate_solto_da_422_e_nao_grava(String campo) {
		String json = switch (campo) {
			case "nome" -> "{\"nome\": \"\\ud800\", \"system_prompt\": \"p\"}";
			case "prompt" -> "{\"nome\": \"ok\", \"system_prompt\": \"\\ud800\"}";
			default -> "{\"nome\": \"ok\", \"system_prompt\": \"p\", \"modelo\": \"\\ud800\"}";
		};
		// Campo com restrição (strip/tamanho) dá o string_unicode do pydantic; str simples (modelo) chega ao SQLite
		// e dá o 422 próprio do Python. Conferido no pydantic 2.13 e na paridade.
		switch (campo) {
			case "nome" -> espera422(criarCru(json), "string_unicode", STRING_UNICODE, "body", "nome");
			case "prompt" -> espera422(criarCru(json), "string_unicode", STRING_UNICODE, "body", "system_prompt");
			default -> espera(criarCru(json), 422, SURROGATE);
		}
		assertThat(contarAgentes()).isZero();
		// port: test_surrogate_solto_em_campo_de_texto_nao_da_500
	}

	@Test
	void ca05_5_modelo_nao_e_validado() {
		assertThat(corpo(criar(com(corpo("A1"), "modelo", "qualquer-coisa-123"))).get("modelo").asString())
				.isEqualTo("qualquer-coisa-123");
		assertThat(corpo(criar(com(corpo("A2"), "modelo", ""))).get("modelo").asString()).isEmpty();
	}

	// --- listar e ver ---

	@Test
	void ca05_5_listar_em_ordem_de_id_no_formato_do_python() {
		long b = agente("B", "pb", "claude-sonnet-5", "[\"historico\"]", 0);
		long a = agente("A", "pa", "claude-opus-5", "[]", 1);
		var r = obter("/api/agentes", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		var lista = corpo(r);
		assertThat(lista.size()).isEqualTo(2);
		assertThat(lista.get(0).get("id").asLong()).isEqualTo(b);
		assertThat(lista.get(1).get("id").asLong()).isEqualTo(a);
		assertThat(lista.get(0).get("ativo").isBoolean()).isTrue();
		assertThat(lista.get(0).get("ativo").asBoolean()).isFalse();
		assertThat(textos(lista.get(0).get("ferramentas"))).containsExactly("historico");
		assertThat(chaves(lista.get(0))).containsExactlyInAnyOrder("id", "nome", "system_prompt", "modelo", "ativo", "criado_em",
				"atualizado_em", "ferramentas");
		assertThat(lista.get(0).get("criado_em").asString()).isEqualTo("2026-10-01T00:00:00");
	}

	@Test
	void ca05_5_lista_vazia_e_um_array_vazio() {
		var r = obter("/api/agentes", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("[]");
	}

	@Test
	void ca05_5_ferramentas_desconhecidas_ou_json_ruim_no_banco_saem_filtradas_sem_500() {
		long ok = agente("ok", "p", "m", "[\"web_search\", \"rm_rf\", \"historico\", 5, null]", 1);
		long objeto = agente("objeto", "p", "m", "{\"a\": 1}", 1);
		long texto = agente("texto", "p", "m", "\"lembretes\"", 1);
		long lembrete = agente("lembrete", "p", "m", "[\"lembretes\", \"central\"]", 1);
		assertThat(textos(corpo(obter("/api/agentes/" + ok, tokenDoDono())).get("ferramentas")))
				.containsExactly("web_search", "historico");
		// json ruim e vazio no banco saíram: a coluna jsonb do PostgreSQL só guarda JSON válido (F1c)
		for (long id : new long[]{objeto, texto}) {
			var r = obter("/api/agentes/" + id, tokenDoDono());
			assertThat(status(r)).as(texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("ferramentas").size()).as("agente " + id).isZero();
		}
		assertThat(textos(corpo(obter("/api/agentes/" + lembrete, tokenDoDono())).get("ferramentas")))
				.containsExactly("lembretes", "central");
		assertThat(status(obter("/api/agentes", tokenDoDono()))).isEqualTo(200);
	}

	@Test
	void ca05_5_ver_um_agente_e_404_quando_nao_existe() {
		long id = agente("Agente Teste");
		var r = obter("/api/agentes/" + id, tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("Agente Teste");
		espera(obter("/api/agentes/9999", tokenDoDono()), 404, AGENTE_NAO_ENCONTRADO);
	}

	// --- editar ---

	@Test
	void ca05_5_editar_troca_tudo_atualiza_o_atualizado_em_e_nao_o_criado_em() {
		long id = agente("Antigo");
		relogio.avancar(java.time.Duration.ofMinutes(5));
		var r = editar(id, mapa("nome", "Novo", "system_prompt", "novo prompt", "modelo", "claude-haiku-4-5", "ferramentas",
				List.of("web_search"), "ativo", false));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var a = corpo(r);
		assertThat(a.get("id").asLong()).isEqualTo(id);
		assertThat(a.get("nome").asString()).isEqualTo("Novo");
		assertThat(a.get("system_prompt").asString()).isEqualTo("novo prompt");
		assertThat(a.get("modelo").asString()).isEqualTo("claude-haiku-4-5");
		assertThat(a.get("ativo").asBoolean()).isFalse();
		assertThat(textos(a.get("ferramentas"))).containsExactly("web_search");
		assertThat(a.get("criado_em").asString()).isEqualTo("2026-10-01T00:00:00");
		assertThat(a.get("atualizado_em").asString()).isEqualTo(agoraLocal());
		assertThat(linhaDoAgente(id)).containsEntry("ferramentas_json", "[\"web_search\"]").containsEntry("ativo", 0L);
	}

	@Test
	void ca05_5_editar_sem_os_campos_opcionais_volta_aos_padroes_como_o_python_que_e_um_put_inteiro() {
		long id = agente("Antigo", "p", "claude-opus-5", "[\"historico\"]", 0);
		var a = corpo(editar(id, corpo("Antigo")));
		assertThat(a.get("modelo").asString()).isEqualTo("claude-sonnet-5");
		assertThat(a.get("ferramentas").size()).isZero();
		assertThat(a.get("ativo").asBoolean()).isTrue();
	}

	@Test
	void ca05_5_editar_com_o_proprio_nome_nao_da_409() {
		long id = agente("Mesmo");
		assertThat(status(editar(id, corpo("Mesmo")))).isEqualTo(200);
	}

	@Test
	void ca05_5_editar_inexistente_da_404_antes_de_conferir_as_ferramentas() {
		espera(editar(9999, com(corpo("x"), "ferramentas", List.of("rm_rf"))), 404, AGENTE_NAO_ENCONTRADO);
		espera(editar(9999, corpo("x")), 404, AGENTE_NAO_ENCONTRADO);
	}

	@Test
	void ca05_5_editar_com_ferramenta_desconhecida_da_422_e_nao_muda_nada() {
		long id = agente("Intacto", "p", "m", "[\"historico\"]", 1);
		var antes = linhaDoAgente(id);
		espera(editar(id, com(corpo("Outro"), "ferramentas", List.of("rm_rf"))), 422,
				"Ferramentas desconhecidas: ['rm_rf']. " + EXISTEM);
		assertThat(linhaDoAgente(id)).isEqualTo(antes);
	}

	@Test
	void ca05_5_editar_invalido_nao_altera_a_linha() {
		long id = agente("Intacto");
		var antes = linhaDoAgente(id);
		espera422(editar(id, corpo("x".repeat(101))), "string_too_long", "String should have at most 100 characters", "body", "nome");
		assertThat(linhaDoAgente(id)).isEqualTo(antes);
		// port: test_nome_acima_de_100_e_422_em_agente_e_servico (o PUT)
	}

	// --- excluir ---

	@Test
	void ca05_5_excluir_da_204_sem_corpo_e_depois_404() {
		long id = agente("Descartavel");
		var r = apagar("/api/agentes/" + id, tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(r.getResponse().getContentAsByteArray()).isEmpty();
		assertThat(linhaDoAgente(id)).isNull();
		espera(obter("/api/agentes/" + id, tokenDoDono()), 404, AGENTE_NAO_ENCONTRADO);
		espera(apagar("/api/agentes/" + id, tokenDoDono()), 404, AGENTE_NAO_ENCONTRADO);
	}

	@Test
	void ca05_5_404_em_ver_editar_e_excluir_um_inexistente() {
		espera(obter("/api/agentes/9999", tokenDoDono()), 404, AGENTE_NAO_ENCONTRADO);
		espera(editar(9999, corpo("x")), 404, AGENTE_NAO_ENCONTRADO);
		espera(apagar("/api/agentes/9999", tokenDoDono()), 404, AGENTE_NAO_ENCONTRADO);
		// port: test_agente_inexistente_404
	}

	@Test
	void ca05_5_excluir_um_nao_apaga_os_outros() {
		long a = agente("A");
		long b = agente("B");
		apagar("/api/agentes/" + a, tokenDoDono());
		assertThat(linhaDoAgente(b)).isNotNull();
		assertThat(contarAgentes()).isEqualTo(1);
	}

	@Test
	void ca05_5_a_resposta_nunca_traz_json_cru_nem_segredo_do_banco() {
		long id = agente("Agente Teste", "p", "m", "[\"historico\"]", 1);
		var r = obter("/api/agentes/" + id, tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		JsonNode a = corpo(r);
		assertThat(a.has("ferramentas_json")).isFalse();
		assertThat(a.get("nome").asString()).isEqualTo("Agente Teste");
	}
}
