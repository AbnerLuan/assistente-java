package br.com.confirmia.assistente.atendimento.envios;

import br.com.confirmia.assistente.base.teste.CategoriaDoErro422;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.atendimento.BaseDoAtendimento;
import br.com.confirmia.assistente.atendimento.painel.EsperaDoLockDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * Base dos testes da spec 16 (envio em massa do ATENDIMENTO). TRAVA ABSOLUTA (CA16.1): a Evolution e SEMPRE a EvolutionFalsa no loopback,
 * que registra cada sendText e cada whatsappNumbers; nenhum teste espera tempo real: o tempo anda pelo RelogioDeTeste (o monotonico anda
 * junto), o sorteio e o SorteioDeTeste e a pausa do laco e a PausaDeTeste. O laco do trabalhador nunca roda sozinho
 * (assistente.atendimento.tarefas-de-fundo=false no profile test): os testes chamam {@code trabalhador.ciclo()}.
 *
 * <p>
 * Dado sintetico: telefones 55119000000NN (DDD 31 so nos casos de nono digito), chaves UUID v4 fixas, o texto
 * {@code Olá! Promoção MARCA26TEXTO só hoje.}, instancias atend-a / atend-b (da BaseDoAtendimento).
 */
@Import(BaseDoEnvioEmMassa.Duplos.class)
public abstract class BaseDoEnvioEmMassa extends BaseDoAtendimento {

	@TestConfiguration
	public static class Duplos {

		@Bean
		@Primary
		SorteioDeTeste sorteioDeTeste() {
			return new SorteioDeTeste();
		}

		@Bean
		@Primary
		PausaDeTeste pausaDeTeste() {
			return new PausaDeTeste();
		}

		@Bean
		@Primary
		EsperaDoLockDeTeste esperaDoLockDeTeste() {
			return new EsperaDoLockDeTeste();
		}
	}

	protected static final String API = "/api/atendimento";
	protected static final String URL = "/envios";
	protected static final String EMOJI = new String(Character.toChars(0x1F600));
	protected static final String FAMILIA = new String(Character.toChars(0x1F468)) + "‍" + new String(Character.toChars(0x1F469))
			+ "‍" + new String(Character.toChars(0x1F467));
	protected static final String TEXTO = "Olá! Promoção MARCA26TEXTO só hoje.";
	/** Todo telefone destinatario dos testes: o padrao sintetico (CA16.1). */
	protected static final Pattern SINTETICO = Pattern.compile("55119000000\\d\\d|55119\\d{8}|5531\\d{8,9}|5542911110000|5542922220000");
	private static final AtomicInteger SEQ = new AtomicInteger(1000);

	@Autowired
	protected TrabalhadorDoEnvioEmMassa trabalhador;
	@Autowired
	protected EnvioEmMassa envio;
	@Autowired
	protected SorteioDeTeste sorteio;
	@Autowired
	protected PausaDeTeste pausa;
	@Autowired
	protected EsperaDoLockDeTeste esperaDoLock;

	protected String tokenDoDono;

	/** A resposta: status, corpo cru em UTF-8 e cabecalhos (como a da 14). */
	public record Resp(MvcResult r) {

		public int status() {
			return r.getResponse().getStatus();
		}

		public String corpo() {
			return new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
		}

		public JsonNode json() {
			return JSON.readTree(corpo());
		}

		public String detail() {
			return json().path("detail").isString() ? json().path("detail").asString() : null;
		}

		/** A categoria de cada erro do 422 ({@link CategoriaDoErro422}, deduzida da msg), na ordem. */
		public List<String> tipos422() {
			var l = new ArrayList<String>();
			json().path("detail").forEach(e -> l.add(CategoriaDoErro422.de(e.path("msg").asString())));
			return l;
		}
	}

	/**
	 * Cada tarefa assincrona numa thread propria: o commonPool do CompletableFuture tem so (nucleos - 1) threads (1, no CI de 2 nucleos), e um
	 * ciclo() preso na falsa "segura" deixaria na fila o encerrar() que o libera.
	 */
	protected static <T> java.util.concurrent.CompletableFuture<T> emThread(java.util.function.Supplier<T> tarefa) {
		var futuro = new java.util.concurrent.CompletableFuture<T>();
		Thread.ofPlatform().daemon().name("teste-envio-em-massa-", 0).start(Propaga.run(() -> {
			try {
				futuro.complete(tarefa.get());
			}
			catch (Throwable erro) {
				futuro.completeExceptionally(erro);
			}
		}));
		return futuro;
	}

	protected static java.util.concurrent.CompletableFuture<Void> emThreadVoid(Runnable tarefa) {
		return emThread(() -> {
			tarefa.run();
			return null;
		});
	}

	protected Resp http(String metodo, String url, String token, String corpo) {
		return http(metodo, url, token, corpo == null ? null : corpo.getBytes(StandardCharsets.UTF_8));
	}

	protected Resp http(String metodo, String url, String token, byte[] corpo) {
		MockHttpServletRequestBuilder b = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo),
				java.net.URI.create(url));
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		if (corpo != null) {
			b.contentType(MediaType.APPLICATION_JSON).content(corpo);
		}
		return new Resp(chamar(b));
	}

	protected Resp get(String url) {
		return http("GET", API + url, tokenDoDono, (String) null);
	}

	protected Resp post(String url, String corpo) {
		return http("POST", API + url, tokenDoDono, corpo);
	}

	protected Resp delete(String url) {
		return http("DELETE", API + url, tokenDoDono, (String) null);
	}

	protected String tokenDe(String login, Map<String, String> permissoes) {
		return tokenDoUsuario(criarUsuario(login, permissoes));
	}

	/** Todas as linhas de uma tabela, ordenadas pela primeira coluna (comparacao de tabelas inteiras, CA16.17). */
	protected List<Map<String, Object>> tabela(String nome) {
		return jdbc.sql("SELECT * FROM " + nome + " ORDER BY 1, 2").query().listOfRows();
	}

	protected List<Map<String, Object>> auditoriaDoAtendimento() {
		return jdbc.sql("SELECT * FROM painel_auditoria WHERE rota LIKE '/api/atendimento%' ORDER BY id").query().listOfRows();
	}

	protected List<String> chaves(JsonNode no) {
		var l = new ArrayList<String>();
		no.propertyNames().forEach(l::add);
		return l;
	}

	@BeforeEach
	void prepararEnvioEmMassa() {
		tokenDoDono = tokenDoDono();
		sorteio.reiniciar();
		pausa.reiniciar();
		esperaDoLock.espera = Duration.ofSeconds(20);
		assertThat(evo.url()).as("TRAVA ABSOLUTA: so a EvolutionFalsa").startsWith("http://127.0.0.1:");
	}

	/** Sem o assentamento da base da 14 (que dorme): so confere que nenhuma vaga de lock nem trava de envio ficou presa. */
	@AfterEach
	void nenhumLockNemTravaPresos() {
		esperarAte(() -> locks.quantos() == 0 && travas.quantas() == 0, 15);
		assertThat(PonteDasFalsas.anthropicPedidos()).as("CA16.18: zero POST /v1/messages").isZero();
	}

	@AfterEach
	void conferirNadaSaiuDoLoopbackNemParaForaDoSeed() {
		for (var e : todosOsEnvios()) {
			String telefone = e.number().replaceAll("@.*$", "");
			assertThat(telefone).as("CA16.1: sendText so para telefone sintetico do seed").matches(SINTETICO);
		}
		assertThat(evo.estranhas()).as("pedidos fora do recorte da falsa").isEmpty();
	}

	// --- dados sinteticos ---

	protected static String tel(int n) {
		return "55119000000" + String.format("%02d", n);
	}

	protected static String jidDe(String telefone) {
		return telefone + SUFIXO;
	}

	protected static String chaveNova() {
		return String.format("%08x-1111-4111-8111-111111111111", SEQ.incrementAndGet());
	}

	protected static List<String> tels(int de, int ate) {
		var l = new ArrayList<String>();
		for (int i = de; i <= ate; i++) {
			l.add(tel(i));
		}
		return l;
	}

	/** O corpo padrao do LoteIn; os pares chave/valor sobrescrevem (valor null vira JSON null). */
	protected Map<String, Object> corpo(Object... kv) {
		var m = new LinkedHashMap<String, Object>();
		m.put("chave", chaveNova());
		m.put("numero_id", numA);
		m.put("nome", null);
		m.put("texto", TEXTO);
		m.put("numeros", List.of(tel(1), tel(2), tel(3)));
		m.put("intervalo_min_s", 30);
		m.put("intervalo_max_s", 200);
		m.put("janela_inicio", "08:00");
		m.put("janela_fim", "20:00");
		m.put("aceite", true);
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return m;
	}

	protected static String json(Object o) {
		return JSON.writeValueAsString(o);
	}

	protected Resp criar(Object... kv) {
		return post(URL, json(corpo(kv)));
	}

	protected Resp criarComo(String token, Object... kv) {
		return http("POST", API + URL, token, json(corpo(kv)));
	}

	protected long novoLote(Object... kv) {
		Resp r = criar(kv);
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		return r.json().path("id").asLong();
	}

	protected Resp acao(long id, String nome) {
		return post(URL + "/" + id + "/" + nome, null);
	}

	protected Resp previa(Object... kv) {
		var m = new LinkedHashMap<String, Object>();
		m.put("numero_id", numA);
		m.put("numeros", List.of(tel(1)));
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return post(URL + "/previa", json(m));
	}

	// --- banco ---

	protected Map<String, Object> lote(long id) {
		return jdbc.sql("SELECT * FROM atendimento_envio_lote WHERE id = ?").param(id).query().listOfRows().stream().findFirst().orElse(null);
	}

	protected List<Map<String, Object>> itens(long loteId) {
		return jdbc.sql("SELECT * FROM atendimento_envio_item WHERE lote_id = ? ORDER BY ordem").param(loteId).query().listOfRows();
	}

	protected List<String> estados(long loteId) {
		return itens(loteId).stream().map(i -> (String) i.get("estado")).toList();
	}

	protected String estadoDoLote(long id) {
		return (String) lote(id).get("estado");
	}

	protected int quantosLotes() {
		return contar("atendimento_envio_lote", "");
	}

	protected static String s(Object o) {
		return o == null ? null : String.valueOf(o);
	}

	protected static long l(Object o) {
		return ((Number) o).longValue();
	}

	protected long inserirLote(long numeroId, String estadoDoLote, String encerradoEm, List<String> telefones, String estadoItem,
			String reservadoEm, String proximo, String jid) {
		String momento = agoraMais(0);
		jdbc.sql("INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, "
				+ "estado, proximo_envio_em, login, aceite_em, criado_em, atualizado_em, encerrado_em) VALUES (?, ?, ?, 30, 200, '08:00', "
				+ "'20:00', ?, ?, 'master', ?, ?, ?, ?)")
				.params(chaveNova(), numeroId, TEXTO, estadoDoLote, proximo, momento, momento, momento, encerradoEm).update();
		long id = jdbc.sql("SELECT max(id) FROM atendimento_envio_lote").query(Long.class).single();
		int ordem = 0;
		for (String t : telefones) {
			jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, reservado_em, atualizado_em) VALUES "
					+ "(?, ?, ?, ?, ?, ?, ?)").params(id, ordem++, t, jid, estadoItem, reservadoEm, momento).update();
		}
		return id;
	}

	protected void numeroEstado(long numeroId, String status) {
		jdbc.sql("UPDATE numero SET status = ? WHERE id = ?").params(status, numeroId).update();
	}

	// --- trabalhador e relogio ---

	protected int ciclo() {
		return trabalhador.ciclo();
	}

	/** Avanca o relogio e roda um ciclo (o {@code em(...)} do Python). */
	protected int em(long segundos) {
		avancar(segundos);
		return ciclo();
	}

	protected void definir(int ano, int mes, int dia, int hora, int minuto, int segundo) {
		relogio.definir(java.time.LocalDateTime.of(ano, mes, dia, hora, minuto, segundo));
		// o token do dono foi emitido no relogio de antes: volta a ser valido no novo instante
		tokenDoDono = tokenDoDono();
	}

	// --- o que a Evolution falsa recebeu ---

	/** Os destinos dos sendText, sem o sufixo do jid, em ordem. */
	protected List<String> enviados() {
		return envios().stream().map(e -> e.number().replaceAll("@.*$", "")).toList();
	}

	protected int totalDeEnvios() {
		return envios().size();
	}

	protected List<String> instanciasDosEnvios() {
		return envios().stream().map(Enviado::instancia).toList();
	}

	/** Os telefones que o trabalhador perguntou ao whatsappNumbers, com a instancia. */
	protected List<String> verificacoes() {
		var l = new ArrayList<String>();
		for (var p : evo.chamadas("numeros")) {
			l.add(p.caminho().substring(p.caminho().lastIndexOf('/') + 1) + ":" + String.join(",", numerosDe(p.corpo())));
		}
		return l;
	}

	protected static List<String> numerosDe(String corpo) {
		var l = new ArrayList<String>();
		JSON.readTree(corpo).path("numbers").forEach(n -> l.add(n.asString()));
		return l;
	}

	protected Long conversaDoPar(long numeroId, String telefone) {
		return conversaId(numeroId, jidDe(telefone));
	}

	protected List<Map<String, Object>> mensagensDaConversa(long conversaId) {
		return jdbc.sql("SELECT * FROM mensagem WHERE conversa_id = ? ORDER BY id").param(conversaId).query().listOfRows();
	}

	/** Spec O5: o envio em massa só anda para cliente liberado pela equipe (a demonstração não precisa); o teste do cliente B o libera como a equipe faria. */
	protected static void liberarEnvioEmMassa(long cliente) {
		try (java.sql.Connection c = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection();
				var s = c.createStatement()) {
			s.execute("INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, motivo, feito_em) VALUES (" + cliente
					+ ", 'envio_em_massa', true, 'Liberado para o teste', now())");
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
