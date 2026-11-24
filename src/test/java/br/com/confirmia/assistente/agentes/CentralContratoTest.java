package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.central.CentralFalsa.Pedido;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * CA11a.15 (D17): contrato e versão. {@code docs/contrato/integracao-openapi.json} é cópia byte a byte da do repo Python
 * (SHA-256 fixado aqui: mude junto com a cópia, pelo {@code /abner:contrato consumir}); toda requisição que cada uma das 16
 * ferramentas monta (e o desfazer por chave e o último) existe no contrato, com método, query, {@code Idempotency-Key} declarada e
 * campos do corpo. O validador é o de {@code test_contrato_central.py} portado, e aponta caminho, query e campo inventados.
 */
@Timeout(300)
class CentralContratoTest extends BaseDaCentral {

	/** O SHA-256 de C:\Git\pessoal\assistente-py\docs\contrato\integracao-openapi.json (info.version "1") quando esta spec foi escrita. */
	static final String SHA256_DO_PYTHON = "456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f";
	static final Path CONTRATO = Path.of("docs/contrato/integracao-openapi.json");

	static JsonNode doc() throws IOException {
		return ServidorLoopback.JSON.readTree(Files.readString(CONTRATO, StandardCharsets.UTF_8));
	}

	@Test
	void ca11a_15_a_copia_do_contrato_tem_o_mesmo_sha256_do_python_e_a_versao_1() throws Exception {
		byte[] bytes = Files.readAllBytes(CONTRATO);
		assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo(SHA256_DO_PYTHON);
		assertThat(doc().get("info").get("version").asString()).isEqualTo("1");
	}

	// port: test_contrato_versionado_e_da_integracao
	@Test
	void ca11a_15_todo_caminho_do_contrato_e_da_integracao() throws Exception {
		JsonNode paths = doc().get("paths");
		assertThat(paths.size()).isPositive();
		paths.propertyNames().forEach(p -> assertThat(p).startsWith(PREFIXO + "/"));
	}

	// --- o validador (test_contrato_central.py:24-65) ---

	static JsonNode operacao(JsonNode doc, String metodo, String caminho) {
		for (var e : doc.get("paths").properties()) {
			var regex = Pattern.compile("^" + e.getKey().replaceAll("\\{[^/]+\\}", "[^/]+") + "$");
			if (regex.matcher(caminho).matches()) {
				return e.getValue().get(metodo.toLowerCase());
			}
		}
		return null;
	}

	private static JsonNode esquema(JsonNode doc, JsonNode refOuEsquema) {
		if (refOuEsquema.has("$ref")) {
			String ref = refOuEsquema.get("$ref").asString();
			return doc.get("components").get("schemas").get(ref.substring(ref.lastIndexOf('/') + 1));
		}
		return refOuEsquema;
	}

	static List<String> problemasDaRequisicao(JsonNode doc, Pedido req) {
		String alvo = req.metodo() + " " + req.caminho();
		JsonNode op = operacao(doc, req.metodo(), req.caminho());
		var erros = new ArrayList<String>();
		if (op == null || op.isNull()) {
			erros.add(alvo + ": n\u00e3o existe no contrato");
			return erros;
		}
		Set<String> query = new LinkedHashSet<>();
		Set<String> headers = new LinkedHashSet<>();
		for (JsonNode p : op.path("parameters")) {
			if ("query".equals(p.path("in").asString())) {
				query.add(p.get("name").asString());
			}
			if ("header".equals(p.path("in").asString())) {
				headers.add(p.get("name").asString().toLowerCase());
			}
		}
		for (String nome : req.params().keySet()) {
			if (!query.contains(nome)) {
				erros.add(alvo + ": par\u00e2metro de query '" + nome + "' n\u00e3o est\u00e1 no contrato");
			}
		}
		if (req.temHeader("idempotency-key") && !headers.contains("idempotency-key")) {
			erros.add(alvo + ": manda Idempotency-Key, mas o contrato n\u00e3o declara");
		}
		boolean escrita = List.of("POST", "PUT", "PATCH", "DELETE").contains(req.metodo());
		if (escrita && headers.contains("idempotency-key") && !req.temHeader("idempotency-key")) {
			erros.add(alvo + ": escrita sem Idempotency-Key");
		}
		if (req.metodo().equals("DELETE") && req.corpo().length > 0) {
			erros.add(alvo + ": DELETE não leva corpo");
		}
		if (List.of("POST", "PUT", "PATCH").contains(req.metodo()) && op.has("requestBody")) {
			JsonNode corpo = req.corpo().length == 0 ? ServidorLoopback.JSON.createObjectNode() : req.json();
			JsonNode sch = esquema(doc, op.get("requestBody").get("content").get("application/json").get("schema"));
			Set<String> propriedades = new LinkedHashSet<>();
			sch.path("properties").propertyNames().forEach(propriedades::add);
			corpo.propertyNames().forEach(campo -> {
				if (!propriedades.contains(campo)) {
					erros.add(alvo + ": campo '" + campo + "' não existe em " + propriedades);
				}
			});
			for (JsonNode obrigatorio : sch.path("required")) {
				if (!corpo.has(obrigatorio.asString())) {
					erros.add(alvo + ": falta o campo obrigatório '" + obrigatorio.asString() + "'");
				}
			}
		}
		return erros;
	}

	static List<String> nomesSemDesfazer() {
		return NOMES.stream().filter(n -> !n.equals("central_desfazer")).toList();
	}

	// port: test_cada_ferramenta_monta_requisicao_do_contrato
	@ParameterizedTest
	@MethodSource("nomesSemDesfazer")
	void ca11a_15_cada_ferramenta_monta_uma_requisicao_que_existe_no_contrato(String nome) throws Exception {
		JsonNode doc = doc();
		String m = "CONTRATO-" + nome;
		var s = emTurno(m, () -> exec(nome, args(nome)));
		assertThat(s.getFirst()).isInstanceOf(String.class);
		assertThat(central.pedidos()).as(nome + " nao chamou a Central").isNotEmpty();
		var erros = new ArrayList<String>();
		central.pedidos().forEach(p -> erros.addAll(problemasDaRequisicao(doc, p)));
		assertThat(erros).isEmpty();
	}

	// port: test_desfazer_pela_chave_e_o_ultimo_estao_no_contrato
	@Test
	void ca11a_15_desfazer_pela_chave_e_o_ultimo_estao_no_contrato() throws Exception {
		JsonNode doc = doc();
		emTurno("CONTRATO-D", () -> exec("central_desfazer", entrada("chave", "CONTRATO:1")), lancar(), desfazer());
		var feitos = central.pedidos().stream().map(p -> p.metodo() + " " + p.relativo()).toList();
		assertThat(feitos).anyMatch(f -> f.startsWith("DELETE /registros/"));
		assertThat(feitos).contains("POST /desfazer-ultimo");
		var erros = new ArrayList<String>();
		central.pedidos().forEach(p -> erros.addAll(problemasDaRequisicao(doc, p)));
		assertThat(erros).isEmpty();
	}

	@Test
	void ca11a_15_a_chave_do_desfazer_com_barra_ou_ponto_continua_no_caminho_do_contrato() throws Exception {
		JsonNode doc = doc();
		for (String chave : List.of("..", "a/b", "%2F", "../catalogo", "\u00e7\u00e3o")) {
			exec("central_desfazer", entrada("chave", chave));
		}
		for (Pedido p : central.pedidos()) {
			assertThat(problemasDaRequisicao(doc, p)).as(p.alvo()).isEmpty();
		}
	}

	// port: test_todo_caminho_que_o_cliente_usa_esta_coberto_aqui
	@Test
	void ca11a_15_todo_executor_esta_coberto_por_esta_lista() {
		assertThat(centralDoCerebro.executores().keySet()).containsAll(NOMES);
		assertThat(centralDoCerebro.executores().keySet().stream().filter(n -> n.startsWith("central_")).toList())
				.containsAll(NOMES);
	}

	static Pedido pedido(String metodo, String alvo, Map<String, String> headers, String corpo) {
		var h = new LinkedHashMap<String, List<String>>();
		headers.forEach((k, v) -> h.put(k.toLowerCase(), List.of(v)));
		return new Pedido(1, metodo, alvo, h, corpo.getBytes(StandardCharsets.UTF_8));
	}

	// port: test_validador_aponta_o_que_quebra_o_contrato
	@Test
	void ca11a_15_o_validador_aponta_caminho_query_e_campo_inventados() throws Exception {
		JsonNode doc = doc();
		String base = PREFIXO;
		assertThat(problemasDaRequisicao(doc, pedido("GET", base + "/nao-existe", Map.of(), "")).getFirst()).endsWith("n\u00e3o existe no contrato");
		assertThat(problemasDaRequisicao(doc, pedido("GET", base + "/metas?inventado=1", Map.of(), "")).getFirst())
				.contains("par\u00e2metro de query 'inventado'");
		var erros = problemasDaRequisicao(doc, pedido("POST", base + "/lancamentos", Map.of("Idempotency-Key", "k:1"), "{\"inventado\":1}"));
		assertThat(erros).anyMatch(e -> e.contains("campo 'inventado'")).anyMatch(e -> e.contains("obrigat\u00f3rio"));
		assertThat(problemasDaRequisicao(doc, pedido("POST", base + "/peso", Map.of(), "{\"pesoKg\":\"80\"}")))
				.anyMatch(e -> e.contains("sem Idempotency-Key"));
		assertThat(problemasDaRequisicao(doc, pedido("GET", base + "/resumo", Map.of("Idempotency-Key", "k"), "")))
				.anyMatch(e -> e.contains("manda Idempotency-Key"));
		assertThat(problemasDaRequisicao(doc, pedido("POST", base + "/peso", Map.of("Idempotency-Key", "k:1"), "{\"pesoKg\":\"80\"}"))).isEmpty();
	}

	// CA11a.15: "Resposta com campo desconhecido e aceita, e 404 nas rotas novas da o texto de ainda nao esta disponivel"
	@Test
	void ca11a_15_central_antiga_e_reconhecida_pelo_404_nas_rotas_novas_e_o_cliente_nao_manda_cabecalho_de_versao() throws Exception {
		central.roteiro(Resp.texto(404, "x"), Resp.texto(404, "x"));
		assertThat(exec("central_carteira")).isEqualTo("A consulta da carteira ainda n\u00e3o est\u00e1 dispon\u00edvel na Central.");
		assertThat(exec("central_fluxo_mes")).isEqualTo("Essa consulta ainda n\u00e3o est\u00e1 dispon\u00edvel na Central.");
		exec("central_resumo");
		for (Pedido p : central.pedidos()) {
			assertThat(p.cabecalhos().keySet()).noneMatch(k -> k.contains("version") || k.contains("versao"));
		}
	}

	// os caminhos que as 37 ferramentas usam estao todos no contrato (e nada fora dele): spec 11c, D12
	@Test
	void ca11a_15_os_caminhos_das_ferramentas_cobrem_exatamente_os_do_cliente() throws Exception {
		JsonNode doc = doc();
		var usados = new LinkedHashSet<String>();
		for (String nome : NOMES) {
			central.zerar();
			exec(nome, args(nome));
			central.pedidos().forEach(p -> {
				usados.add(p.metodo() + " " + p.relativo());
				assertThat(problemasDaRequisicao(doc, p)).as(p.metodo() + " " + p.alvo()).isEmpty();
			});
		}
		assertThat(usados).contains("POST /lancamentos", "POST /peso", "POST /refeicoes", "POST /treinos", "POST /estudos",
				"POST /desfazer-ultimo", "GET /resumo", "GET /catalogo", "GET /carteira", "GET /fluxo/mes", "GET /lancamentos", "GET /metas", "GET /saude",
				"GET /estudos", "GET /proventos", "GET /compras");
		assertThat(usados).contains("GET /contas-orcamento", "POST /contas-orcamento/ajustar", "POST /contas-orcamento/encerrar",
				"PATCH /lancamentos/12", "DELETE /lancamentos/12", "PATCH /pendencias/7", "POST /contas-orcamento", "POST /compras/3/comprar",
				"POST /movimentacoes", "GET /movimentacoes", "PATCH /movimentacoes/31", "DELETE /movimentacoes/31", "PUT /saldos-manuais",
				"POST /snapshots", "GET /carteira/simular-aporte", "GET /independencia");
		assertThat(usados).hasSize(37);
		Stream.of("/lancamentos", "/peso", "/refeicoes", "/treinos", "/estudos").forEach(r -> assertThat(doc.get("paths").has(PREFIXO + r)).isTrue());
	}
}
