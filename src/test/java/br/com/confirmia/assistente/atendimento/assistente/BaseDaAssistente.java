package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.agentes.EsperaDeTeste;
import br.com.confirmia.assistente.agentes.PonteDaAssistente;
import br.com.confirmia.assistente.agentes.PonteDaAssistente.Chamada;
import br.com.confirmia.assistente.agentes.PonteDaAssistente.Item;
import br.com.confirmia.assistente.atendimento.AmbienteDeTeste;
import br.com.confirmia.assistente.atendimento.BaseDoAtendimento;
import br.com.confirmia.assistente.atendimento.painel.BaseDoPainelDoAtendimento;
import br.com.confirmia.assistente.nucleo.AmbienteDoProcesso;
import br.com.confirmia.assistente.nucleo.Segredos;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 17 (assistente técnica do ATENDIMENTO). A {@link BaseDoPainelDoAtendimento} da 14 (HTTP por MockMvc, sessão
 * do dono ou de usuário) com: a Anthropic falsa da spec 10 como ROTEIRO ({@link PonteDaAssistente}, a {@code ClienteFalso} do Python),
 * o relógio na sexta 16/10/2026 14:30 (o INICIO do {@code atend} do Python), documentos SINTÉTICOS num diretório temporário
 * ({@code assistente.docs.dir}, nunca o {@code docs/} real), a {@code EsperaDeTeste} no lugar do sono real e a
 * {@link ConfigDaAssistenteDeTeste} no lugar do ambiente (D5). Todo teste termina sem nenhum pedido fora do contrato à falsa, com zero
 * {@code sendText} na EvolutionFalsa e zero pedidos à EmpresaFalsa (CA17, preâmbulo). Dado sintético: example.com, jids 5542999990NNN,
 * segredos inventados.
 */
@Import({ BaseDoAtendimento.Duplos.class, BaseDaAssistente.DuplosDaAssistente.class })
public abstract class BaseDaAssistente extends BaseDoPainelDoAtendimento {

	public static final String R_SITUACAO = "/assistente";
	public static final String R_FIOS = "/assistente/fios";
	public static final String R_PERGUNTAR = "/assistente/perguntar";
	public static final String TABELA = "assistente_tecnica_mensagem";
	public static final Set<String> SO_ESCREVEM = Set.of(TABELA, "painel_auditoria");
	public static final String CHAVE_API = PonteDaAssistente.chave();
	public static final String ABRE = "<dados_nao_confiaveis";
	public static final String FECHA = "</dados_nao_confiaveis>";
	public static final List<String> TODAS_AS_FERRAMENTAS = List.of("buscar_logs", "estado_numeros", "situacao_integracao",
			"pedidos_recentes", "config_numero", "mensagens_conversa", "ler_documento");
	public static final List<String> DOCUMENTOS = List.of("manual-tecnico", "contrato-gateway-empresa", "guia-atendimento");
	public static final Map<String, String> SO_ASSISTENTE = Map.of("atendimento_assistente", "ver");
	public static final Pattern TAG = Pattern.compile("<dados_nao_confiaveis ferramenta=\"([a-z_]+)\">\\n(.*)\\n</dados_nao_confiaveis>",
			Pattern.DOTALL);
	public static final String BOLETO = "Cadê meu boleto? " + new String(Character.toChars(0x1F600)) + " ação";
	public static final String TEXTO_LIMITE = "Limite de perguntas atingido; tente de novo mais tarde";
	public static final String TEXTO_NAO_CONFIGURADA = "A assistente técnica não está configurada neste servidor";

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final DateTimeFormatter MILIS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");
	private static final Path DOCS = pastaDeDocumentos();

	private static Path pastaDeDocumentos() {
		try {
			return Files.createTempDirectory("docs-sinteticos-17");
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void docsDaAssistente(DynamicPropertyRegistry registro) {
		registro.add("assistente.docs.dir", DOCS::toString);
	}

	@TestConfiguration
	public static class DuplosDaAssistente {

		@Bean
		@Primary
		ConfigDaAssistenteDeTeste configDaAssistenteDeTeste(Segredos segredos, Environment ambiente) {
			return new ConfigDaAssistenteDeTeste(segredos, ambiente);
		}

		/** O ambiente do "processo" é um mapa (propriedades teste.ambiente.NOME), como na 13a: os segredos da CA17.23 entram por aqui. */
		@Bean
		@Primary
		AmbienteDoProcesso ambienteDeTeste17(ConfigurableEnvironment env) {
			return new AmbienteDeTeste(env);
		}

		@Bean
		@Primary
		EsperaDeTeste esperaDaAssistente() {
			return new EsperaDeTeste();
		}
	}

	/**
	 * A {@link ConfigDaAssistente} dos testes (D5): por padrão lê o que a produção leria (a {@link Segredos} e a propriedade
	 * {@code assistente.atendimento.assistente-modelo}); o teste troca o valor CRU (a chave ausente, {@code ""}, {@code "   "}, o modelo com
	 * espaços), e o {@code strip}, o padrão {@code claude-sonnet-5-5} e o {@code configurada()} continuam sendo da produção.
	 */
	public static final class ConfigDaAssistenteDeTeste implements ConfigDaAssistente {

		private static final String PADRAO = new String("\0padrao");
		private final Segredos segredos;
		private final Environment ambiente;
		public volatile String chave = PADRAO;
		public volatile String modelo = PADRAO;

		ConfigDaAssistenteDeTeste(Segredos segredos, Environment ambiente) {
			this.segredos = segredos;
			this.ambiente = ambiente;
		}

		public void zerar() {
			chave = PADRAO;
			modelo = PADRAO;
		}

		@Override
		public String chaveDaApi() {
			return chave == PADRAO ? segredos.anthropicApiKey() : chave;
		}

		@Override
		public String modeloPedido() {
			return modelo == PADRAO ? ambiente.getProperty("assistente.atendimento.assistente-modelo") : modelo;
		}
	}

	@Autowired
	protected AssistenteTecnica assistente;
	@Autowired
	protected FerramentasDaAssistente ferramentas;
	@Autowired
	protected LacoDaAssistente laco;
	@Autowired
	protected ConfigDaAssistenteDeTeste config17;
	@Autowired
	protected EsperaDeTeste espera17;
	/** O log da assistente (DEBUG, ambos os nomes de logger): o caplog do Python. */
	protected LogDaAssistente logs;

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	@BeforeEach
	void prepararAssistente() throws IOException {
		logs = new LogDaAssistente();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		// O token do dono nasce na base do painel, ANTES de o relógio ir para 16/10 (com o relógio de 12/10 ele já venceria): refaz com o relógio novo
		tokenDoDono = tokenDoDono();
		PonteDaAssistente.zerar();
		config17.zerar();
		espera17.zerar();
		ferramentas.restaurarTodasParaTeste();
		laco.restaurarParaTeste();
		documentos(Map.of());
	}

	@AfterEach
	void conferirContratoDaAssistente() {
		logs.close();
		ferramentas.restaurarTodasParaTeste();
		laco.restaurarParaTeste();
		assertThat(PonteDaAssistente.forasDoContrato()).as("CA17.28: todo pedido é POST /v1/messages com a chave sintética").isEmpty();
		assertThat(todosOsEnvios()).as("a assistente nunca envia ao WhatsApp").isEmpty();
		if (empresa != null) {
			assertThat(empresa.quantos()).as("a assistente nunca chama a empresa").isZero();
		}
	}

	// --- documentos sintéticos (D9) ---

	/** Grava os três documentos sintéticos (mais de 500 caracteres cada); {@code trocas} (nome -> conteúdo) vence o padrão, {@code null} apaga. */
	protected void documentos(Map<String, String> trocas) throws IOException {
		for (String nome : DOCUMENTOS) {
			Path arquivo = DOCS.resolve(nome + ".md");
			String conteudo = trocas.containsKey(nome) ? trocas.get(nome) : documentoPadrao(nome);
			if (conteudo == null) {
				Files.deleteIfExists(arquivo);
			}
			else {
				Files.write(arquivo, conteudo.getBytes(StandardCharsets.UTF_8));
			}
		}
	}

	protected static String documentoPadrao(String nome) {
		String base = switch (nome) {
			case "manual-tecnico" -> "# Manual técnico do atendimento\n\nTemas: 440, sombra, gateway, retorno, AGUARDANDO_AUTENTICACAO, NAO_ASSOCIADO.\n"
					+ "## Problemas comuns\nO cabeçalho vai como Bearer com validade de 5 minutos.\n";
			case "contrato-gateway-empresa" -> "# Contrato do gateway (sintético)\n\nCampos e erros do gateway da empresa example.com.\n";
			default -> "# Guia do atendimento (sintético)\n\nComo o time técnico opera o atendimento.\n";
		};
		return base + "linha de enchimento sintética para passar de quinhentos caracteres. ".repeat(10);
	}

	/** O texto do documento como o prompt o leva (CRLF e CR viram LF, como o {@code read_text} do Python). */
	protected static String comoOPythonLe(String bruto) {
		return bruto.replace("\r\n", "\n").replace("\r", "\n");
	}

	protected static String lerDocumento(String nome) throws IOException {
		return comoOPythonLe(Files.readString(DOCS.resolve(nome + ".md")));
	}

	protected static Path pastaDeDocs() {
		return DOCS;
	}

	// --- HTTP ---

	protected Resp perguntar(String pergunta) {
		return perguntar(pergunta, null, tokenDoDono);
	}

	protected Resp perguntar(String pergunta, String fioId) {
		return perguntar(pergunta, fioId, tokenDoDono);
	}

	protected Resp perguntarComo(String token, String pergunta) {
		return perguntar(pergunta, null, token);
	}

	protected Resp perguntar(String pergunta, String fioId, String token) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("pergunta", pergunta);
		if (fioId != null) {
			corpo.put("fio_id", fioId);
		}
		return http("POST", API + R_PERGUNTAR, token, JSON.writeValueAsString(corpo));
	}

	protected Resp perguntarComCorpo(String corpoCru) {
		return http("POST", API + R_PERGUNTAR, tokenDoDono, corpoCru);
	}

	/** A resposta tem de ser 200; devolve o JSON. */
	protected JsonNode ok(Resp r) {
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		return r.json();
	}

	protected JsonNode perguntarOk(String pergunta) {
		return ok(perguntar(pergunta));
	}

	protected String tokenDe(String login, Map<String, String> permissoes, boolean unused) {
		return tokenDe(login, permissoes);
	}

	/** Usuário do painel com as permissões dadas (o {@code criar_usuario} do Python) e o token dele. */
	protected Usuario usuario(String login, Map<String, String> permissoes) {
		long id = criarUsuario(login, permissoes);
		return new Usuario(id, tokenDoUsuario(id));
	}

	protected record Usuario(long id, String token) {
	}

	// --- banco ---

	protected List<Map<String, Object>> linhas() {
		return jdbc.sql("SELECT * FROM " + TABELA + " ORDER BY id").query().listOfRows();
	}

	protected long totalDeLinhas() {
		return jdbc.sql("SELECT count(*) FROM " + TABELA).query(Long.class).single();
	}

	/** {nome da tabela -> quantas linhas}, menos as de {@code excluir} (o {@code contagens} do Python). */
	protected Map<String, Long> contagens(Set<String> excluir) {
		var r = new TreeMap<String, Long>();
		for (String nome : jdbc.sql("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
			.query(String.class).list()) {
			if (!excluir.contains(nome)) {
				r.put(nome, jdbc.sql("SELECT count(*) FROM \"" + nome + "\"").query(Long.class).single());
			}
		}
		return r;
	}

	protected Map<String, Long> contagens() {
		return contagens(Set.of());
	}

	protected String agoraMenos(long minutos, boolean milissegundos) {
		var t = LocalDateTime.now(relogio).minusMinutes(minutos);
		return t.format(milissegundos ? MILIS : SEGUNDOS);
	}

	protected long logServidor(long minutosAtras, String nivel, String origem, String mensagem, String traceback) {
		jdbc.sql("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, traceback) VALUES (?, ?, ?, ?, ?)")
			.params(agoraMenos(minutosAtras, true), nivel, origem, mensagem, traceback).update();
		return jdbc.sql("SELECT max(id) FROM log_servidor").query(Long.class).single();
	}

	protected long logServidor(long minutosAtras, String nivel, String origem, String mensagem) {
		return logServidor(minutosAtras, nivel, origem, mensagem, null);
	}

	/** Pedido do atendimento: o {@code pedido(...)} do Python (concluído, real, empresa/gateway, 200, 321 ms, responder). */
	protected long pedido(long conversaId, long minutosAtras, int n, Object... extra) {
		var colunas = new LinkedHashMap<String, Object>();
		colunas.put("pedido_id", String.format("ped-%04d", n));
		colunas.put("conversa_id", conversaId);
		colunas.put("modo", "real");
		colunas.put("iniciado_em", agoraMenos(minutosAtras, false));
		colunas.put("concluido_em", agoraMenos(minutosAtras, false));
		colunas.put("provedor", "empresa");
		colunas.put("transporte", "gateway");
		colunas.put("http_status", 200);
		colunas.put("duracao_ms", 321);
		colunas.put("acao", "responder");
		colunas.put("mensagens_json", "[\"RESPOSTA-QUE-NAO-PODE-VAZAR\"]");
		for (int i = 0; i < extra.length; i += 2) {
			colunas.put((String) extra[i], extra[i + 1]);
		}
		String nomes = String.join(", ", colunas.keySet());
		String marcas = String.join(", ", java.util.Collections.nCopies(colunas.size(), "?"));
		jdbc.sql("INSERT INTO atendimento_pedido (" + nomes + ") VALUES (" + marcas + ")").params(new ArrayList<>(colunas.values())).update();
		return jdbc.sql("SELECT max(id) FROM atendimento_pedido").query(Long.class).single();
	}

	/** O {@code cenario} do Python: logs, uma conversa do atendimento com 2 mensagens e dois pedidos, em torno de 14:30 de 16/10/2026. */
	protected Cenario cenario() {
		long conversa = semearConversa(numA, CLI, "Cliente", "ia");
		long m1 = mensagem(conversa, "user", BOLETO, agoraMenos(40, false), null);
		mensagem(conversa, "assistant", "Já vou verificar.", agoraMenos(39, false), null);
		logServidor(60 * 24 * 10, "ERROR", "assistente.velho", "erro de 10 dias atrás");
		logServidor(120, "INFO", "assistente.agendador", "info das 12h30");
		logServidor(90, "WARNING", "assistente.gateway", "aviso 100% estranho_ do gateway");
		logServidor(40, "ERROR", "assistente.gateway", "gateway respondeu 502", "Traceback: boom na linha 7");
		logServidor(10, "ERROR", "assistente.endpoint", "timeout no endpoint");
		pedido(conversa, 30, 1, "ultima_msg_cliente_id", m1, "erro", "http_5xx", "http_status", 502, "gateway_status", "ENVIADA_IA", "motivo",
				"m".repeat(400));
		pedido(conversa, 20, 2, "ultima_msg_cliente_id", m1);
		return new Cenario(conversa, m1);
	}

	protected record Cenario(long conversa, long msg) {
	}

	protected void semearPerguntas(int n, long minutosAtras, Long usuarioId, String login) {
		for (int i = 0; i < n; i++) {
			jdbc.sql("INSERT INTO " + TABELA + " (fio_id, usuario_id, login, papel, texto, criado_em) VALUES (?, ?, ?, 'user', 'q', ?)")
				.params("f" + usuarioId + "-" + i, usuarioId, login, agoraMenos(minutosAtras, false)).update();
		}
	}

	protected void semearFio(String fio, int n, String prefixo) {
		for (int i = 0; i < n; i++) {
			jdbc.sql("INSERT INTO " + TABELA + " (fio_id, usuario_id, login, papel, texto, criado_em) VALUES (?, NULL, 'master', ?, ?, ?)")
				.params(fio, i % 2 == 0 ? "user" : "assistant", prefixo + " " + i, agoraMenos(300 - i, false)).update();
		}
	}

	// --- o que a falsa viu ---

	protected static List<JsonNode> chamadas() {
		return PonteDaAssistente.chamadas();
	}

	protected static JsonNode chamada(int i) {
		return PonteDaAssistente.chamadas().get(i);
	}

	protected static void roteiro(Item... itens) {
		PonteDaAssistente.roteiro(itens);
	}

	protected static Chamada pede(String nome, Object entrada) {
		return PonteDaAssistente.chamada(nome, entrada);
	}

	protected static Item varias(Chamada... chamadas) {
		return PonteDaAssistente.varias(chamadas);
	}

	protected static Item resposta(String texto) {
		return PonteDaAssistente.texto(texto);
	}

	protected static Map<String, Object> mapa2(Object... kv) {
		return mapa(kv);
	}

	/** Os blocos {@code tool_result} da última mensagem da chamada. */
	protected static List<JsonNode> resultados(JsonNode chamada) {
		var l = new ArrayList<JsonNode>();
		JsonNode ultima = chamada.path("messages").get(chamada.path("messages").size() - 1);
		for (JsonNode b : ultima.path("content")) {
			if ("tool_result".equals(b.path("type").asString())) {
				l.add(b);
			}
		}
		return l;
	}

	/** O JSON de dentro do envelope de dados não confiáveis (o {@code desembrulhar} do Python). */
	protected static JsonNode desembrulhar(String texto) {
		var m = TAG.matcher(texto);
		assertThat(m.matches()).as(texto.substring(0, Math.min(200, texto.length()))).isTrue();
		return JSON.readTree(m.group(2));
	}

	protected static JsonNode saida(JsonNode chamada, int indice) {
		return desembrulhar(resultados(chamada).get(indice).path("content").asString());
	}

	protected static boolean ehErro(JsonNode toolResult) {
		return toolResult.path("is_error").asBoolean(false);
	}

	/** Executa a ferramenta como o laço (todas as permissões, chamada interna) e desembrulha. */
	protected JsonNode ferramenta(String nome, Object... kv) {
		return ferramentaCom(nome, mapa(kv)).saida();
	}

	protected record Saida(JsonNode saida, boolean erro, String texto) {
	}

	protected Saida ferramentaCom(String nome, Object args) {
		var r = ferramentas.executar(nome, args);
		return new Saida(desembrulhar(r.texto()), r.erro(), r.texto());
	}

	protected static List<String> textos(JsonNode array) {
		var l = new ArrayList<String>();
		array.forEach(x -> l.add(x.asString()));
		return l;
	}

	protected static List<String> campo(JsonNode lista, String chave) {
		var l = new ArrayList<String>();
		for (JsonNode x : lista) {
			l.add(x.path(chave).asString());
		}
		return l;
	}

	/** As 40 perguntas simultâneas e afins: cada tarefa é uma chamada HTTP ao POST. */
	protected List<Resp> emParaleloPerguntas(int n, String prefixo, String token) {
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < n; i++) {
			String p = prefixo + i;
			tarefas.add(() -> perguntar(p, null, token));
		}
		return emParalelo(tarefas);
	}

	protected static String repetir(String s, int n) {
		return s.repeat(n);
	}

	protected static String pontoDeCodigo(int cp) {
		return new String(Character.toChars(cp));
	}
}
