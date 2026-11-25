package br.com.confirmia.assistente.servicos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.painel.BaseDePainel;

/**
 * CA05.9: o CRUD de serviços no PESSOAL: formato do Python ({@code servico_saida}: sem {@code headers_json}, com
 * {@code headers}, {@code ativo} e {@code permite_rede_interna} bool) e as regras do {@code ServicoIn} (nome de 1 a 100,
 * {@code webhook_url} em {@code ^https?://}, {@code headers} por {@code validar_headers}, cada violação com a sua mensagem
 * no 422), 404 e os 409. Os valores dos cabeçalhos saem mascarados ({@code ••••••}) para quem tem {@code servicos} ver.
 * Portado de test_api.py (serviços), test_volta6.py (headers) e test_painel_api.py (nome acima de 100, header unicode).
 */
class ServicosCrudTest extends BaseDePainel {

	private static final String MASCARA = "••••••";
	private static final String URL = "https://servico.exemplo.test/hook";
	private static final String NAO_ENCONTRADO = "Serviço não encontrado";
	private static final String NOME_REPETIDO = "Já existe um serviço com esse nome";
	private static final String PADRAO = "String should match pattern '^https?://'";

	private MvcResult criar(Map<String, ?> corpo) {
		return post("/api/servicos", tokenDoDono(), corpo);
	}

	private MvcResult editar(long id, Map<String, ?> corpo) {
		return put("/api/servicos/" + id, tokenDoDono(), corpo);
	}

	private static Map<String, Object> base(String nome) {
		return mapa("nome", nome, "webhook_url", URL);
	}

	private static Map<String, Object> com(Map<String, Object> base, Object... pares) {
		var m = new LinkedHashMap<>(base);
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	private static Map<String, String> headers(String... pares) {
		var m = new LinkedHashMap<String, String>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put(pares[i], pares[i + 1]);
		}
		return m;
	}

	private static String msgHeader(String mensagem) {
		return "Value error, " + mensagem;
	}

	// --- criar e formato ---

	@Test
	void ca05_9_criar_devolve_201_com_o_formato_do_python_e_grava_o_json_dos_headers_como_o_python() {
		var r = criar(mapa("nome", "Loja", "webhook_url", "https://loja.exemplo.test/wh", "headers",
				headers("Authorization", "Bearer x", "X-Api-Key", "k")));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var s = corpo(r);
		assertThat(chaves(s)).containsExactlyInAnyOrder("id", "nome", "webhook_url", "ativo", "criado_em",
				"permite_rede_interna", "headers");
		assertThat(s.get("nome").asString()).isEqualTo("Loja");
		assertThat(s.get("webhook_url").asString()).isEqualTo("https://loja.exemplo.test/wh");
		assertThat(s.get("ativo").isBoolean()).isTrue();
		assertThat(s.get("ativo").asBoolean()).isTrue();
		assertThat(s.get("permite_rede_interna").isBoolean()).isTrue();
		assertThat(s.get("permite_rede_interna").asBoolean()).isFalse();
		assertThat(s.get("criado_em").asString()).isEqualTo(agoraLocal());
		assertThat(s.get("headers").get("Authorization").asString()).isEqualTo("Bearer x");
		assertThat(chaves(s.get("headers"))).containsExactly("Authorization", "X-Api-Key");
		assertThat(s.has("headers_json")).isFalse();
		assertThat(linhaDoServico(s.get("id").asLong())).containsEntry("headers_json",
				"{\"Authorization\": \"Bearer x\", \"X-Api-Key\": \"k\"}").containsEntry("ativo", 1L)
				.containsEntry("permite_rede_interna", 0L);
		// port: test_crud_servico
	}

	@Test
	void ca05_9_sem_headers_o_padrao_e_vazio_e_o_json_e_chaves_vazias() {
		var s = corpo(criar(base("Sem headers")));
		assertThat(s.get("headers").isObject()).isTrue();
		assertThat(s.get("headers").size()).isZero();
		assertThat(linhaDoServico(s.get("id").asLong())).containsEntry("headers_json", "{}");
	}

	@Test
	void ca05_9_o_nome_perde_os_espacos_e_o_limite_e_de_100_pontos_de_codigo() {
		assertThat(corpo(criar(base("  Loja  "))).get("nome").asString()).isEqualTo("Loja");
		assertThat(status(criar(base("n".repeat(100))))).isEqualTo(201);
		assertThat(status(criar(base("\uD83C\uDF89".repeat(100))))).isEqualTo(201);
		espera422(criar(base("m".repeat(101))), "string_too_long", "String should have at most 100 characters", "body", "nome");
		espera422(criar(base("\uD83C\uDF89".repeat(101))), "string_too_long", "String should have at most 100 characters",
				"body", "nome");
		espera422(criar(base("")), "string_too_short", "String should have at least 1 character", "body", "nome");
		espera422(criar(base("   ")), "string_too_short", "String should have at least 1 character", "body", "nome");
		assertThat(contarServicos()).isEqualTo(3);
		// port: test_nome_acima_de_100_e_422_em_agente_e_servico
	}

	@ParameterizedTest
	@ValueSource(strings = {"ftp://x", "javascript:alert(1)", "", "servico.invalid/hook", "//x.exemplo.test", " http://x",
			"file:///etc/passwd", "HTTP://x", "Https://x", "htp://x", "http:/x", "http//x"})
	void ca05_9_webhook_url_fora_do_padrao_da_422_string_pattern_mismatch(String url) {
		espera422(criar(mapa("nome", "x", "webhook_url", url)), "string_pattern_mismatch", PADRAO, "body", "webhook_url");
		assertThat(contarServicos()).isZero();
		// port: test_servico_invalido_422, test_ca40_5_url_invalida_422_sem_chamar
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://x", "https://servico.exemplo.test/hook?token=abc#f", "http://[::1]:8080/x", "https://a",
			"http://localhost"})
	void ca05_9_webhook_url_que_comeca_com_http_ou_https_e_aceita_sem_resolver_nada(String url) {
		var r = criar(mapa("nome", "ok", "webhook_url", url));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_url").asString()).isEqualTo(url);
	}

	@Test
	void ca05_9_campos_faltando_ou_de_tipo_errado_dao_o_422_do_pydantic() {
		assertThat(erros(json("POST", "/api/servicos", tokenDoDono(), "{}"))).containsExactly(
				erro("missing", "Field required", "body", "nome"), erro("missing", "Field required", "body", "webhook_url"));
		espera422(criar(mapa("nome", null, "webhook_url", URL)), "string_type", "Input should be a valid string", "body", "nome");
		espera422(criar(mapa("nome", "x", "webhook_url", 5)), "string_type", "Input should be a valid string", "body",
				"webhook_url");
		espera422(criar(com(base("x"), "headers", "X-A: 1")), "dict_type", "Input should be a valid dictionary", "body",
				"headers");
		espera422(criar(com(base("x"), "headers", List.of("a"))), "dict_type", "Input should be a valid dictionary", "body",
				"headers");
		espera422(criar(com(base("x"), "headers", Map.of("a", 1))), "string_type", "Input should be a valid string", "body",
				"headers", "a");
		espera422(criar(com(base("x"), "headers", Map.of("X-A", List.of("a")))), "string_type",
				"Input should be a valid string", "body", "headers", "X-A");
		espera422(criar(com(base("x"), "ativo", "talvez")), "bool_type",
				"Input should be a valid boolean", "body", "ativo");
		assertThat(contarServicos()).isZero();
	}

	@Test
	void ca05_9_campo_extra_e_ignorado() {
		var r = criar(com(base("x"), "id", 99, "foo", 1));
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("id").asLong()).isNotEqualTo(99);
	}

	// --- cada mensagem do validar_headers, de ponta a ponta ---

	@Test
	void ca05_9_nome_de_header_invalido_da_422_value_error_com_a_mensagem_do_python() {
		espera422(criar(com(base("x"), "headers", headers("bad name", "v"))), "value_error",
				msgHeader("Nome de header inválido: 'bad name'. Use só letras, dígitos e !#$%&'*+-.^_`|~"), "body", "headers");
		espera422(criar(com(base("x"), "headers", headers("João", "x"))), "value_error",
				msgHeader("Nome de header inválido: 'João'. Use só letras, dígitos e !#$%&'*+-.^_`|~"), "body", "headers");
		assertThat(contarServicos()).isZero();
		// port: test_header_nome_invalido_422, test_servico_headers_unicode_422
	}

	@Test
	void ca05_9_header_controlado_pelo_cliente_da_422() {
		espera422(criar(com(base("x"), "headers", headers("Host", "x"))), "value_error",
				msgHeader("O header 'Host' é controlado pelo cliente HTTP e não pode ser definido"), "body", "headers");
		espera422(criar(com(base("x"), "headers", headers("content-length", "1"))), "value_error",
				msgHeader("O header 'content-length' é controlado pelo cliente HTTP e não pode ser definido"), "body",
				"headers");
		espera422(criar(com(base("x"), "headers", headers("Transfer-Encoding", "gzip"))), "value_error",
				msgHeader("O header 'Transfer-Encoding' é controlado pelo cliente HTTP e não pode ser definido"), "body",
				"headers");
	}

	@Test
	void ca05_9_header_duplicado_sem_diferenciar_caixa_da_422() {
		espera422(criar(com(base("x"), "headers", headers("X-Token", "a", "x-token", "b"))), "value_error",
				msgHeader("O header 'x-token' aparece mais de uma vez (maiúsculas e minúsculas não diferenciam)"), "body",
				"headers");
		// port: test_mesmo_header_com_caixa_diferente_nao_vira_dois
	}

	@Test
	void ca05_9_valor_nao_ascii_so_espacos_ou_controle_da_422_cada_um_com_a_sua_mensagem() {
		espera422(criar(com(base("x"), "headers", headers("X-A", "João"))), "value_error",
				msgHeader("O valor do header 'X-A' tem caracteres fora do ASCII (acentos, emoji): o cliente HTTP não consegue enviá-lo"),
				"body", "headers");
		espera422(criar(com(base("x"), "headers", headers("X-A", "\uD83D\uDE80"))), "value_error",
				msgHeader("O valor do header 'X-A' tem caracteres fora do ASCII (acentos, emoji): o cliente HTTP não consegue enviá-lo"),
				"body", "headers");
		espera422(criar(com(base("x"), "headers", headers("X-A", "   "))), "value_error",
				msgHeader("O valor do header 'X-A' só tem espaços"), "body", "headers");
		espera422(criar(com(base("x"), "headers", headers("X-A", "a\r\nX-Evil: 1"))), "value_error",
				msgHeader("O valor do header 'X-A' tem caracteres de controle (quebra de linha, \\x00...)"), "body", "headers");
		espera422(criar(com(base("x"), "headers", headers("X-A", "a\u0000"))), "value_error",
				msgHeader("O valor do header 'X-A' tem caracteres de controle (quebra de linha, \\x00...)"), "body", "headers");
		assertThat(contarServicos()).isZero();
		// port: test_header_valor_invalido_422
	}

	@Test
	void ca05_9_a_422_do_header_nao_ecoa_o_valor_dos_outros_headers() {
		var r = criar(com(base("x"), "headers", headers("Authorization", "Bearer segredo-do-servico-XYZ", "X-A", "açaí")));
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain("segredo-do-servico");
	}

	@Test
	void ca05_9_os_valores_dos_headers_perdem_os_espacos_das_pontas_e_o_banco_guarda_o_limpo() {
		var s = corpo(criar(com(base("x"), "headers", headers("Authorization", "  Bearer abc  ", "X-T", "\tabc\t", "X-M",
				"a\tb"))));
		assertThat(s.get("headers").get("Authorization").asString()).isEqualTo("Bearer abc");
		assertThat(s.get("headers").get("X-T").asString()).isEqualTo("abc");
		assertThat(s.get("headers").get("X-M").asString()).isEqualTo("a\tb");
		assertThat(linhaDoServico(s.get("id").asLong()).get("headers_json").toString())
				.isEqualTo("{\"Authorization\": \"Bearer abc\", \"X-T\": \"abc\", \"X-M\": \"a\\tb\"}");
		// port: test_header_aceito_pela_api_tem_que_ser_enviavel (a parte do strip)
	}

	@Test
	void ca05_9_nome_de_header_com_todos_os_tchar_e_valor_com_tab_no_meio_passam() {
		var h = headers("X!#$%&'*+-.^_`|~0aZ", "a\tb", "Authorization", "Bearer abc.def-ghi_=", "X-Vazio", "");
		var r = criar(com(base("x"), "headers", h));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		h.forEach((k, v) -> assertThat(corpo(r).get("headers").get(k).asString()).isEqualTo(v));
		// port: test_header_nome_com_todos_os_tchar_e_valor_com_tab_no_meio_ok
	}

	@Test
	void ca05_9_header_enorme_ascii_nao_da_500() {
		var r = criar(com(base("x"), "headers", headers("X-A", "a".repeat(100_000), "X-" + "b".repeat(10_000), "c")));
		assertThat(status(r)).isIn(201, 422);
		// port: test_header_enorme_ascii_nao_da_500
	}

	@Test
	void ca05_9_header_invalido_no_put_nao_altera_a_linha() {
		long id = servico("S", URL, "{\"X-A\": \"ok\"}", 1, 0);
		var r = editar(id, com(base("S"), "headers", headers("X-A", "a\r\nb")));
		assertThat(status(r)).isEqualTo(422);
		assertThat(linhaDoServico(id)).containsEntry("headers_json", "{\"X-A\": \"ok\"}");
		// port: test_header_valor_invalido_no_put_nao_altera
	}

	@Test
	void ca05_9_surrogate_solto_no_nome_da_422_e_nao_grava() {
		var r = json("POST", "/api/servicos", tokenDoDono(), "{\"nome\": \"\\ud800\", \"webhook_url\": \"http://x\"}");
		// nome tem restrição de tamanho: string_unicode do pydantic, como no Python (pydantic 2.13, paridade)
		espera422(r, "string_unicode", "Input should be a valid string, unable to parse raw data as a unicode string",
				"body", "nome");
		assertThat(contarServicos()).isZero();
		for (String json : new String[]{"{\"nome\": \"s\", \"webhook_url\": \"http://x\", \"headers\": {\"X-A\": \"\\ud800\"}}",
				"{\"nome\": \"s\", \"webhook_url\": \"http://x\", \"headers\": {\"\\ud800\": \"v\"}}"}) {
			assertThat(status(json("POST", "/api/servicos", tokenDoDono(), json))).as(json).isBetween(400, 499);
		}
		assertThat(contarServicos()).isZero();
	}

	// --- listar, ver ---

	@Test
	void ca05_9_listar_em_ordem_de_id_e_ver_um() {
		long b = servico("B", "http://b.exemplo.test", "{\"X-A\": \"1\"}", 0, 0);
		long a = servico("A", "http://a.exemplo.test", "{}", 1, 1);
		var lista = corpo(obter("/api/servicos", tokenDoDono()));
		assertThat(lista.size()).isEqualTo(2);
		assertThat(lista.get(0).get("id").asLong()).isEqualTo(b);
		assertThat(lista.get(0).get("ativo").asBoolean()).isFalse();
		assertThat(lista.get(0).get("headers").get("X-A").asString()).isEqualTo("1");
		assertThat(lista.get(1).get("permite_rede_interna").isBoolean()).isTrue();
		assertThat(lista.get(1).get("permite_rede_interna").asBoolean()).isTrue();
		var um = obter("/api/servicos/" + a, tokenDoDono());
		assertThat(status(um)).isEqualTo(200);
		assertThat(corpo(um).get("nome").asString()).isEqualTo("A");
	}

	@Test
	void ca05_9_lista_vazia_e_array_vazio_e_headers_json_nulo_ou_vazio_no_banco_vira_objeto_vazio() {
		var r = obter("/api/servicos", tokenDoDono());
		assertThat(texto(r).replace(" ", "")).isEqualTo("[]");
		// no SQLite o headers_json podia ficar vazio; a coluna json do PostgreSQL só guarda JSON válido, e o mínimo é o objeto vazio
		long id = servico("S", URL, "{}", 1, 0);
		var s = corpo(obter("/api/servicos/" + id, tokenDoDono()));
		assertThat(s.get("headers").isObject()).isTrue();
		assertThat(s.get("headers").size()).isZero();
	}

	// --- máscara ---

	@Test
	void ca05_9_quem_so_tem_ver_recebe_os_valores_mascarados_na_lista_e_no_detalhe() {
		long id = servico("Com segredo", URL, "{\"Authorization\": \"Bearer segredo-xyz\", \"X-Api-Key\": \"chave-123\"}", 1, 0);
		servico("Sem headers", "http://x.exemplo.test", "{}", 1, 0);
		String ver = usuario("leitor", Map.of("servicos", "ver"));
		var lista = obter("/api/servicos", ver);
		assertThat(status(lista)).isEqualTo(200);
		var h = corpo(lista).get(0).get("headers");
		assertThat(chaves(h)).containsExactly("Authorization", "X-Api-Key");
		assertThat(h.get("Authorization").asString()).isEqualTo(MASCARA);
		assertThat(h.get("X-Api-Key").asString()).isEqualTo(MASCARA);
		assertThat(corpo(lista).get(1).get("headers").size()).isZero();
		var um = obter("/api/servicos/" + id, ver);
		assertThat(corpo(um).get("headers").get("Authorization").asString()).isEqualTo(MASCARA);
		assertThat(texto(lista)).doesNotContain("segredo-xyz").doesNotContain("chave-123");
		assertThat(texto(um)).doesNotContain("segredo-xyz").doesNotContain("chave-123");
		assertThat(MASCARA).isEqualTo("\u2022".repeat(6));
	}

	@Test
	void ca05_9_o_dono_e_quem_tem_editar_veem_os_valores_de_verdade() {
		long id = servico("Com segredo", URL, "{\"Authorization\": \"Bearer segredo-xyz\"}", 1, 0);
		for (String token : new String[]{tokenDoDono(), usuario("editor", Map.of("servicos", "editar"))}) {
			assertThat(corpo(obter("/api/servicos/" + id, token)).get("headers").get("Authorization").asString())
					.isEqualTo("Bearer segredo-xyz");
			assertThat(corpo(obter("/api/servicos", token)).get(0).get("headers").get("Authorization").asString())
					.isEqualTo("Bearer segredo-xyz");
		}
	}

	@Test
	void ca05_9_a_mascara_nunca_chega_ao_banco_nem_a_quem_edita() {
		long id = servico("S", URL, "{\"X-A\": \"valor-real\"}", 1, 0);
		obter("/api/servicos/" + id, usuario("leitor", Map.of("servicos", "ver")));
		assertThat(linhaDoServico(id)).containsEntry("headers_json", "{\"X-A\": \"valor-real\"}");
		var r = editar(id, com(base("S"), "headers", headers("X-A", "novo-valor")));
		assertThat(corpo(r).get("headers").get("X-A").asString()).isEqualTo("novo-valor");
	}

	// --- editar ---

	@Test
	void ca05_9_editar_troca_os_campos_mantem_o_criado_em_e_devolve_o_formato() {
		long id = servico("Antigo", "http://velho.exemplo.test", "{\"X-A\": \"1\"}", 1, 0);
		var r = editar(id, mapa("nome", "Novo", "webhook_url", "https://novo.exemplo.test/x", "headers", headers("X-B", "2"),
				"ativo", false));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var s = corpo(r);
		assertThat(s.get("nome").asString()).isEqualTo("Novo");
		assertThat(s.get("webhook_url").asString()).isEqualTo("https://novo.exemplo.test/x");
		assertThat(s.get("ativo").asBoolean()).isFalse();
		assertThat(chaves(s.get("headers"))).containsExactly("X-B");
		assertThat(s.get("criado_em").asString()).isEqualTo("2026-10-01T00:00:00");
		assertThat(linhaDoServico(id)).containsEntry("headers_json", "{\"X-B\": \"2\"}");
	}

	@Test
	void ca05_9_editar_sem_headers_zera_os_headers_como_o_python_que_e_um_put_inteiro() {
		long id = servico("S", URL, "{\"X-A\": \"1\"}", 1, 0);
		var s = corpo(editar(id, base("S")));
		assertThat(s.get("headers").size()).isZero();
		assertThat(linhaDoServico(id)).containsEntry("headers_json", "{}");
	}

	@Test
	void ca05_9_editar_invalido_nao_altera_nada() {
		long id = servico("Intacto");
		var antes = linhaDoServico(id);
		espera422(editar(id, base("x".repeat(101))), "string_too_long", "String should have at most 100 characters", "body", "nome");
		assertThat(editar(id, mapa("nome", "ok", "webhook_url", "ftp://x")).getResponse().getStatus()).isEqualTo(422);
		assertThat(linhaDoServico(id)).isEqualTo(antes);
	}

	// --- 404 e 409 ---

	@Test
	void ca05_9_inexistente_da_404_em_ver_editar_e_excluir() {
		espera(obter("/api/servicos/77", tokenDoDono()), 404, NAO_ENCONTRADO);
		espera(editar(77, base("a")), 404, NAO_ENCONTRADO);
		espera(apagar("/api/servicos/77", tokenDoDono()), 404, NAO_ENCONTRADO);
		// port: test_servico_inexistente_404
	}

	@Test
	void ca05_9_nome_duplicado_da_409_ao_criar_e_ao_editar_e_nada_muda() {
		long s = servico("S");
		espera(criar(base("S")), 409, NOME_REPETIDO);
		assertThat(contarServicos()).isEqualTo(1);
		long outro = corpo(criar(base("Outro"))).get("id").asLong();
		espera(editar(outro, base("S")), 409, NOME_REPETIDO);
		assertThat(linhaDoServico(outro)).containsEntry("nome", "Outro");
		assertThat(status(editar(s, base("S")))).as("o próprio nome").isEqualTo(200);
	}

	@Test
	void ca05_9_destino_em_uso_da_409_ao_excluir_e_ao_desativar_com_a_lista_no_repr() {
		long s = servico("S");
		long n = principal("teste");
		conversa(n, "5500000000001@s.whatsapp.net", "SERVICO", s, 1, null);
		conversa(n, "5500000000002@s.whatsapp.net", "SERVICO", s, 0, null);
		String esperado = "Ainda é destino de: ['5500000000001@s.whatsapp.net', '5500000000002@s.whatsapp.net']. "
				+ "Mude o destino delas antes.";
		espera(apagar("/api/servicos/" + s, tokenDoDono()), 409, esperado);
		var r = editar(s, mapa("nome", "Outro", "webhook_url", "http://b.exemplo.test", "headers", headers(), "ativo", false));
		espera(r, 409, esperado);
		assertThat(linhaDoServico(s)).containsEntry("nome", "S").containsEntry("ativo", 1L)
				.containsEntry("webhook_url", "https://servico.exemplo.test/hook");
		// port: test_servico_duplicado_409_e_em_uso_409, test_desativar_servico_em_uso_com_rename_nao_aplica_nada
	}

	@Test
	void ca05_9_so_ao_desativar_e_so_para_o_tipo_servico() {
		long s = servico("S", URL, "{}", 0, 0);
		long n = principal("teste");
		conversa(n, "5500000000001@s.whatsapp.net", "SERVICO", s, 1, null);
		// já inativo em uso continua editável
		assertThat(status(editar(s, com(base("S2"), "ativo", false)))).isEqualTo(200);
		// serviço usado só por AGENTE de mesmo id pode desativar
		long livre = servico("Livre");
		long a = agente("A");
		jdbc.sql("UPDATE agente SET id = ? WHERE id = ?").params(livre, a).update();
		conversa(n, "5500000000002@s.whatsapp.net", "AGENTE", livre, 1, null);
		assertThat(status(editar(livre, com(base("Livre"), "ativo", false)))).isEqualTo(200);
		assertThat(status(apagar("/api/servicos/" + livre, tokenDoDono()))).isEqualTo(204);
		// port: test_servico_ja_inativo_em_uso_continua_editavel, test_desativar_servico_usado_so_por_agente_de_mesmo_id_pode
	}

	@Test
	void ca05_9_depois_de_mudar_o_destino_desativar_e_excluir_passam() {
		long s = servico("S");
		long a = agente("A");
		long n = principal("teste");
		long c = conversa(n, "5500000000001@s.whatsapp.net", "SERVICO", s, 1, null);
		assertThat(status(editar(s, com(base("S"), "ativo", false)))).isEqualTo(409);
		jdbc.sql("UPDATE conversa SET destino_tipo = 'AGENTE', destino_id = ? WHERE id = ?").params(a, c).update();
		assertThat(status(editar(s, com(base("S"), "ativo", false)))).isEqualTo(200);
		assertThat(status(apagar("/api/servicos/" + s, tokenDoDono()))).isEqualTo(204);
		// port: test_desativar_servico_depois_de_mudar_destino_da_conversa
	}

	@Test
	void ca05_9_excluir_da_204_sem_corpo() {
		long s = servico("S");
		var r = apagar("/api/servicos/" + s, tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(r.getResponse().getContentAsByteArray()).isEmpty();
		assertThat(linhaDoServico(s)).isNull();
	}

	@Test
	void ca05_9_duas_criacoes_simultaneas_do_mesmo_nome_dao_um_201_e_o_resto_409() throws Exception {
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 6; i++) {
			tarefas.add(() -> criar(base("Concorrente")));
		}
		var codigos = emParalelo(tarefas).stream().map(r -> status(r)).sorted().toList();
		assertThat(codigos).containsExactly(201, 409, 409, 409, 409, 409);
		assertThat(contarServicos()).isEqualTo(1);
	}
}
