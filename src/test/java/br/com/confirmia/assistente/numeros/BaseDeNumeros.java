package br.com.confirmia.assistente.numeros;

import br.com.confirmia.assistente.base.teste.CategoriaDoErro422;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;
import br.com.confirmia.assistente.base.teste.Propaga;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes dos Números (spec 02), de caixa-preta: HTTP por MockMvc, o banco por SQL e a Evolution por
 * {@link EvolutionFalsa}. Só depende dos nomes que a spec fixa (rotas, corpos, propriedades). Perfil e Evolution
 * vêm do contexto: use {@link NumerosComEvolution} (Evolution viva) ou {@link NumerosSemEvolution} (porta fechada).
 */
public abstract class BaseDeNumeros extends TesteBase {

	public static final String SEGREDO_DO_WEBHOOK = "segredo-webhook-sintetico-dos-testes-0123456789";
	/** base64url(HMAC-SHA256(SEGREDO_DO_WEBHOOK, instância)) sem "=", calculado em Python com o venv do repo. */
	public static final Map<String, String> TOKEN_DO_WEBHOOK = Map.of(
			"teste", "ggy06cMPWXAPYZKF7BYV_VSujGAAD3puPuNvVdg7ySI",
			"b", "YWLOPcpsqdLJ1tTFf3QXA493AR3StThUs6KPmp01q10",
			"atend-teste", "epXo40Bf6dNQlEYq5GErSCvQe5vrp5kLWN78JRomB9U",
			"nova-1", "H_sqOer98fJJ8IFQMKZu4CK6X52BM9QLLVrNErdxNXU",
			"atend-b", "aquPzNTciFEVIg4Ox__TZNQ7GkYaubsqbnSECnVTvZE",
			"atend-nova", "Zoaw-vvRNrP8bmoZxENCCSzL-cHXidCiLVXoo7sk7nA",
			"c", "PW1UuCrwIG4Seb84lXjAbJm1L9pSsMUIcLhyxqKWZ0Y",
			"a".repeat(40), "o4PinHHV0aQQP8OODDWPUPXaf1X2KiPGOBjExltjlHY");
	/** O BOT_URL_INTERNA dos testes já sem a barra final (o application.properties de teste a traz com ela). */
	public static final String BOT_URL = "http://127.0.0.1:1";
	public static final String JID_DO_BOT = "5500000000001@s.whatsapp.net";
	public static final String OUTRO_JID = "5500000000002@s.whatsapp.net";
	public static final long MAIOR_INTEGER = Long.MAX_VALUE;

	public static final List<String> CHAVES_DO_NUMERO = List.of("id", "instancia", "apelido", "telefone", "status",
			"status_em", "principal", "ativo", "destino_padrao", "conversas", "motivo", "proxima_tentativa", "aviso", "conexao");

	@Autowired
	protected Environment env;
	/** O estado em memoria da conexao (spec 07, D3): zerado a cada teste, como a fixture estado_dos_numeros_zerado. */
	@Autowired
	protected br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes estadoDasConexoes;
	protected final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	protected long idDoPrincipal;

	@BeforeEach
	void prepararNumeros() {
		evo.zerar();
		// O EstadoDasConexoes e singleton do contexto e sobrevive entre testes; no Python a fixture reseta o estado
		// (reiniciar_estado) e o teste da spec 03 zera tambem _pareamentos, _criando e _ciclos_sem_resposta
		estadoDasConexoes.reiniciarTudo();
		idDoPrincipal = semearNumero(principal(), "Principal", 1, 1, "desconhecido", null, null);
	}

	@AfterEach
	void evolutionSemIntrusos() {
		// Nenhum envio de WhatsApp, nenhuma rota fora do recorte e nenhum pedido sem a apikey
		assertThat(evo.estranhas()).as("pedidos fora do recorte (/message/*, /chat/*...)").isEmpty();
		assertThat(evo.semChave()).as("pedidos sem a apikey certa").isEmpty();
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().startsWith("/message/") || p.caminho().startsWith("/chat/"));
	}

	// --- perfil ---

	protected boolean atendimento() {
		return "ATENDIMENTO".equals(env.getProperty("assistente.perfil"));
	}

	/** O nome da instância no perfil do contexto: "b" no PESSOAL, "atend-b" no ATENDIMENTO. */
	protected String inst(String nome) {
		return atendimento() ? "atend-" + nome : nome;
	}

	protected String principal() {
		return inst("teste");
	}

	// --- dados ---

	protected long semearNumero(String instancia, String apelido, int principal, int ativo, String status,
			String statusEm, String telefone) {
		jdbc.sql("INSERT INTO numero (instancia, apelido, principal, ativo, status, status_em, telefone, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, '2026-10-01T00:00:00')")
				.params(instancia, apelido, principal, ativo, status, statusEm, telefone)
				.update();
		return jdbc.sql("SELECT id FROM numero WHERE instancia = ?").param(instancia).query(Long.class).single();
	}

	protected long semearNumero(String instancia) {
		return semearNumero(instancia, instancia.toUpperCase(), 0, 1, "desconhecido", null, null);
	}

	protected long semearNumero(String instancia, String status, String statusEm) {
		return semearNumero(instancia, instancia.toUpperCase(), 0, 1, status, statusEm, null);
	}

	protected long semearAgente(int ativo) {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ativo, criado_em, atualizado_em) "
				+ "VALUES (?, 'prompt sintetico', 'modelo-falso', ?, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
				.params("agente-" + System.nanoTime(), ativo)
				.update();
		return jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
	}

	protected long semearServico(int ativo) {
		jdbc.sql("INSERT INTO servico (nome, webhook_url, ativo, criado_em) "
				+ "VALUES (?, 'https://servico.example.com/hook', ?, '2026-10-01T00:00:00')")
				.params("servico-" + System.nanoTime(), ativo)
				.update();
		return jdbc.sql("SELECT max(id) FROM servico").query(Long.class).single();
	}

	protected long semearConversa(long numeroId, String jid) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) "
				+ "VALUES (?, ?, 'individual', '2026-10-01T00:00:00')")
				.params(numeroId, jid)
				.update();
		return jdbc.sql("SELECT max(id) FROM conversa").query(Long.class).single();
	}

	protected Map<String, Object> linha(long id) {
		return jdbc.sql("SELECT * FROM numero WHERE id = ?").param(id).query().listOfRows().stream()
				.findFirst().orElse(null);
	}

	protected Map<String, Object> linha(String instancia) {
		return jdbc.sql("SELECT * FROM numero WHERE instancia = ?").param(instancia).query().listOfRows().stream()
				.findFirst().orElse(null);
	}

	protected int contarNumeros() {
		return jdbc.sql("SELECT count(*) FROM numero").query(Integer.class).single();
	}

	protected List<Map<String, Object>> todosOsNumeros() {
		return jdbc.sql("SELECT * FROM numero ORDER BY id").query().listOfRows();
	}

	/** Tudo o que há no banco, em texto, para procurar segredo. */
	protected String despejoDoBanco() {
		var partes = new ArrayList<String>();
		for (String t : jdbc.sql(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT')")
				.query(String.class)
				.list()) {
			partes.add(jdbc.sql("SELECT * FROM \"" + t + "\"").query().listOfRows().toString());
		}
		return String.join("\n", partes);
	}

	// --- pedidos ---

	protected static String corpoJson(Object... pares) {
		var mapa = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			mapa.put((String) pares[i], pares[i + 1]);
		}
		return JSON.writeValueAsString(mapa);
	}

	protected MvcResult enviar(String metodo, String url, String token, String corpo) {
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		if (corpo != null) {
			b.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
		}
		return chamar(b);
	}

	/** Como {@link #enviar}, mas uma exceção que escapa do controller vira o 500 do servidor. */
	protected int statusOuErro500(String metodo, String url, String token, String corpo) {
		try {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url);
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (corpo != null) {
				b.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
			}
			return mvc.perform(b).andReturn().getResponse().getStatus();
		}
		catch (Exception erro) {
			return 500;
		}
	}

	protected MvcResult get(String url) {
		return enviar("GET", url, tokenDoDono(), null);
	}

	protected MvcResult post(String url, String corpo) {
		return enviar("POST", url, tokenDoDono(), corpo);
	}

	protected MvcResult patch(long id, String corpo) {
		return enviar("PATCH", "/api/numeros/" + id, tokenDoDono(), corpo);
	}

	protected MvcResult delete(long id) {
		return enviar("DELETE", "/api/numeros/" + id, tokenDoDono(), null);
	}

	protected MvcResult cadastrar(String instancia, String apelido) {
		return post("/api/numeros", corpoJson("instancia", instancia, "apelido", apelido));
	}

	protected MvcResult sincronizar(long id) {
		return post("/api/numeros/" + id + "/sincronizar-webhook", null);
	}

	protected MvcResult consultarStatus(long id) {
		return get("/api/numeros/" + id + "/status");
	}

	/** O corpo do GET /status, exigindo o 200. */
	protected JsonNode statusOk(long id) {
		var r = consultarStatus(id);
		assertThat(status(r)).as("GET /status: " + texto(r)).isEqualTo(200);
		return corpo(r);
	}

	protected MvcResult desconectar(long id) {
		return post("/api/numeros/" + id + "/desconectar", null);
	}

	/** Como {@link TesteBase#corpo}, mas corpo vazio ou que não é JSON vira um nó ausente (a falha sai clara no assert). */
	protected static JsonNode corpo(MvcResult r) {
		String t = texto(r);
		if (t.isBlank()) {
			return JSON.missingNode();
		}
		try {
			return JSON.readTree(t);
		}
		catch (RuntimeException erro) {
			return JSON.missingNode();
		}
	}

	/** O id do número recém-cadastrado: exige o 201. */
	protected static long idCriado(MvcResult r) {
		assertThat(status(r)).as("cadastro: " + texto(r)).isEqualTo(201);
		return corpo(r).path("id").asLong();
	}

	protected JsonNode numeroDaLista(long id) {
		var lista = get("/api/numeros");
		assertThat(status(lista)).as("GET /api/numeros: " + texto(lista)).isEqualTo(200);
		for (JsonNode n : corpo(lista)) {
			if (n.get("id").asLong() == id) {
				return n;
			}
		}
		return null;
	}

	/** O corpo do webhook/set do Python para a instância (o token vem do HMAC calculado em Python). */
	protected static JsonNode corpoEsperadoDoWebhook(String instancia) {
		return JSON.readTree("{\"webhook\":{\"enabled\":true,\"url\":\"" + BOT_URL + "/webhook/evolution/" + instancia
				+ "/" + TOKEN_DO_WEBHOOK.get(instancia) + "\",\"byEvents\":false,\"base64\":false,"
				+ "\"events\":[\"MESSAGES_UPSERT\",\"CONNECTION_UPDATE\",\"QRCODE_UPDATED\"]}}");
	}

	/** Solta as tarefas ao mesmo tempo (uma thread cada) e devolve os resultados na ordem. */
	protected static <T> List<T> emParalelo(List<java.util.function.Supplier<T>> tarefas) throws Exception {
		var pool = java.util.concurrent.Executors.newFixedThreadPool(tarefas.size());
		var prontos = new java.util.concurrent.CountDownLatch(tarefas.size());
		var largada = new java.util.concurrent.CountDownLatch(1);
		var futuros = new ArrayList<java.util.concurrent.Future<T>>();
		try {
			for (var tarefa : tarefas) {
				futuros.add(pool.submit(Propaga.call(() -> {
					prontos.countDown();
					largada.await();
					return tarefa.get();
				})));
			}
			assertThat(prontos.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
			largada.countDown();
			var saida = new ArrayList<T>();
			for (var f : futuros) {
				saida.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
			}
			return saida;
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- conferências ---

	protected static void espera(MvcResult r, int status, String detail) {
		assertThat(status(r)).as(texto(r)).isEqualTo(status);
		assertThat(corpo(r).path("detail").asString()).as("detail: " + texto(r)).isEqualTo(detail);
	}

	protected static void espera502(MvcResult r, String erro) {
		assertThat(status(r)).as(texto(r)).isEqualTo(502);
		assertThat(corpo(r).propertyNames()).containsExactlyInAnyOrder("ok", "erro");
		assertThat(corpo(r).get("ok").asBoolean()).isFalse();
		assertThat(corpo(r).get("erro").asString()).isEqualTo(erro);
	}

	/**
	 * Um erro de validação (ADR-004): só loc e msg; {@code tipo} é a categoria deduzida da msg ({@link CategoriaDoErro422}). O parâmetro
	 * {@code ctx} é o ctx do pydantic, que o handler descarta: fica na assinatura só como documentação dos casos e
	 * não é conferido.
	 */
	protected static void espera422Pydantic(MvcResult r, String tipo, String msg, JsonNode ctx, Object... loc) {
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		JsonNode lista = corpo(r).path("detail");
		assertThat(lista.isArray()).as("detail é a lista do pydantic: " + texto(r)).isTrue();
		assertThat(lista.size()).as(texto(r)).isEqualTo(1);
		JsonNode e = lista.get(0);
		assertThat(CategoriaDoErro422.de(e.get("msg").asString())).isEqualTo(tipo);
		var esperadoLoc = new ArrayList<String>();
		for (Object o : loc) {
			esperadoLoc.add(String.valueOf(o));
		}
		var obtidoLoc = new ArrayList<String>();
		e.get("loc").forEach(x -> obtidoLoc.add(x.asString()));
		assertThat(obtidoLoc).isEqualTo(esperadoLoc);
		assertThat(e.get("msg").asString()).isEqualTo(msg);
		// ADR-004: cada item só com loc e msg, nesta ordem
		assertThat(e.propertyNames()).as("chaves do item: " + texto(r)).containsExactly("loc", "msg");
	}

	protected static JsonNode ctx(String json) {
		return JSON.readTree(json);
	}

	protected List<Map<String, Object>> auditoriaDeNumeros() {
		return jdbc.sql("SELECT * FROM painel_auditoria WHERE rota LIKE '/api/numeros%' ORDER BY id").query().listOfRows()
				.stream()
				.map(l -> {
					var m = new LinkedHashMap<String, Object>();
					l.forEach((k, v) -> m.put(k, v instanceof Integer i ? (Object) i.longValue() : v));
					return (Map<String, Object>) m;
				})
				.toList();
	}
}
