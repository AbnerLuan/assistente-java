package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.central.CentralFalsa;
import br.com.confirmia.assistente.central.ConfigDaCentral;
import br.com.confirmia.assistente.nucleo.TokenNoLog;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 11a (Central). Herda tudo da base da spec 10 (Evolution, Anthropic e serviços falsos no loopback,
 * lock, relógio de teste) e junta a {@link CentralFalsa}: TRAVA ABSOLUTA (CA11a.1), a Central é sempre um servidor do loopback
 * em porta efêmera, e o token é sintético. No AfterEach (garantia 5): o valor do token da Central não aparece em nenhum corpo
 * enviado à Anthropic (prompt e tool_result), à Evolution, nem no log (cru e como o console o escreve, com o DEBUG do
 * org.apache.hc ligado).
 *
 * <p>
 * Interface de produção esperada: {@code CentralDoCerebro} (spec 10) preenchido por {@code central.FerramentasDaCentral};
 * {@code central.ConfigDaCentral}; {@code nucleo.TokenNoLog.definirTokenDaCentral(String)}. Nada além disso é referenciado: as
 * classes {@code ErroCentral}/{@code ErroIncerto} são reconhecidas pelo nome simples, para os testes não dependerem do pacote.
 */
public abstract class BaseDaCentral extends BaseDoCerebro {

	public static final String TOKEN = CentralFalsa.TOKEN;
	public static final String DONO = JID1;
	public static final String OUTRO = "5500000000077@s.whatsapp.net";
	public static final String GRUPO_CENTRAL = "120363000000000077@g.us";
	public static final String PREFIXO = CentralFalsa.PREFIXO;
	/** O telefone do bot nos testes da Central: o dono (MEU_NUMERO 5500000000001) não pode ser o próprio bot. */
	public static final String TELEFONE_DO_BOT = "5500000000050";

	/** As 37 ferramentas do grupo central, na ordem do D16 da spec 11c (as 16 da 11a, as 5 da 11b e as 16 da 11c). */
	public static final List<String> NOMES = List.of("central_lancar", "central_peso", "central_refeicao", "central_treino",
			"central_estudo", "central_desfazer", "central_resumo", "central_catalogo", "central_carteira", "central_fluxo_mes",
			"central_lancamentos", "central_metas", "central_saude", "central_estudos", "central_proventos", "central_compras",
			"central_revisao", "central_pendencia_criar", "central_pendencias", "central_pendencia_concluir",
			"central_pendencia_reabrir", "central_contas", "central_conta_ajustar", "central_conta_encerrar",
			"central_lancamento_editar", "central_lancamento_excluir", "central_pendencia_editar", "central_conta_criar",
			"central_compra_comprar", "central_movimentacao_lancar", "central_movimentacoes", "central_movimentacao_editar",
			"central_movimentacao_excluir", "central_saldo_manual", "central_snapshot", "central_simular_aporte",
			"central_independencia");
	/** As 16 da spec 11a, na ordem do recurso (os testes da 11a que conferem o recurso da 11a usam estas). */
	public static final List<String> NOMES_11A = NOMES.subList(0, 16);
	/** As 16 que a spec 11c traz (46: contas; 47: edições; 48: investimentos), na ordem do D16. */
	public static final List<String> NOMES_11C = NOMES.subList(21, 37);
	/** As 12 escritas novas da 11c (a spec diz 13, mas 16 menos as 4 leituras são 12) (as que passam pelo _resultado_de_escrita, D7). */
	public static final List<String> ESCRITAS_11C = List.of("central_conta_ajustar", "central_conta_encerrar",
			"central_lancamento_editar", "central_lancamento_excluir", "central_pendencia_editar", "central_conta_criar",
			"central_compra_comprar", "central_movimentacao_lancar", "central_movimentacao_editar", "central_movimentacao_excluir",
			"central_saldo_manual", "central_snapshot");
	public static final List<String> ESCRITAS = List.of("central_lancar", "central_peso", "central_refeicao", "central_treino",
			"central_estudo");
	public static final List<String> NOVAS = List.of("central_fluxo_mes", "central_lancamentos", "central_metas", "central_saude",
			"central_estudos", "central_proventos", "central_compras");

	/** Argumentos mínimos válidos de cada ferramenta (o ARGS do test_qa_central.py). */
	public static Map<String, Object> args(String nome) {
		return switch (nome) {
			case "central_lancar" -> entrada("tipo", "DESPESA", "valor", "45,90", "categoria", "Mercado");
			case "central_peso" -> entrada("pesoKg", "82,4");
			case "central_refeicao" -> entrada("kcal", 500);
			case "central_treino" -> entrada("modalidade", "Corrida", "distanciaKm", "5,2", "duracaoMin", 28);
			case "central_estudo" -> entrada("assunto", "inglês", "minutos", 30);
			case "central_fluxo_mes" -> entrada("competencia", "2026-10");
			case "central_lancamentos" -> entrada("busca", "mercado", "ano", 2026, "tipo", "DESPESA", "limite", 5);
			case "central_metas", "central_estudos" -> entrada("ano", 2026);
			case "central_saude" -> entrada("data", "2026-10-18");
			case "central_proventos" -> entrada("ano", 2026, "mes", 3);
			case "central_revisao" -> entrada("competencia", "2026-09");
			case "central_pendencia_criar" -> entrada("titulo", "Pagar IPVA");
			case "central_pendencia_concluir", "central_pendencia_reabrir" -> entrada("id", 7);
			case "central_contas" -> entrada("competencia", "2026-11");
			case "central_conta_ajustar" -> entrada("conta", "luz", "valor", "280,50");
			case "central_conta_encerrar" -> entrada("conta", "academia", "aPartirDe", "2026-12");
			case "central_lancamento_editar" -> entrada("id", 12, "valor", "152,30");
			case "central_lancamento_excluir" -> entrada("id", 12);
			case "central_pendencia_editar" -> entrada("id", 7, "prazo", "2026-11-28");
			case "central_conta_criar" -> entrada("nome", "Internet", "valor", "119,90", "categoria", "Moradia");
			case "central_compra_comprar" -> entrada("id", 3, "valorPago", "3.200");
			case "central_movimentacao_lancar" -> entrada("tipo", "COMPRA", "ativo", "BBAS3", "quantidade", "10", "precoUnitario", "27,50");
			case "central_movimentacoes" -> entrada("ativo", "BBAS3", "desde", "2026-01-01", "tipo", "COMPRA", "limite", 20);
			case "central_movimentacao_editar" -> entrada("id", 31, "precoUnitario", "27,80");
			case "central_movimentacao_excluir" -> entrada("id", 31);
			case "central_saldo_manual" -> entrada("ativo", "CDB Inter", "valor", "32.450");
			case "central_simular_aporte" -> entrada("valor", "3.000");
			default -> entrada();
		};
	}

	private static final Map<String, String> SOBRESCRITAS = new LinkedHashMap<>();
	private static final AtomicInteger SEQUENCIA = new AtomicInteger();

	/**
	 * Uma propriedade da Central que um teste-filho quer diferente (URL fechada, vazia ou sem DNS, token curto, número...), com o
	 * valor CRU (espaços e barras valem). Chame no {@code @DynamicPropertySource} do filho: o Spring roda o do filho ANTES do
	 * deste (mesmo truque da spec 10), que aplica e limpa, para não vazar para o contexto de outra classe.
	 */
	protected static void sobrescrever(String chave, String valor) {
		synchronized (SOBRESCRITAS) {
			SOBRESCRITAS.put(chave, valor);
		}
	}

	protected static void sobrescreverUrlDaCentral(String url) {
		sobrescrever("assistente.central.url", url);
	}

	@DynamicPropertySource
	static void falsaDaCentral(DynamicPropertyRegistry registro) {
		Map<String, String> doFilho;
		synchronized (SOBRESCRITAS) {
			doFilho = new LinkedHashMap<>(SOBRESCRITAS);
			SOBRESCRITAS.clear();
		}
		doFilho.forEach((chave, valor) -> registro.add(chave, () -> valor));
		if (!doFilho.containsKey("assistente.central.url")) {
			registro.add("assistente.central.url", () -> CentralFalsa.compartilhada().url());
		}
	}

	protected final CentralFalsa central = CentralFalsa.compartilhada();
	@Autowired(required = false)
	protected CentralDoCerebro centralDoCerebro;
	@Autowired(required = false)
	protected ConfigDaCentral config;
	protected LogCompleto logCompleto;

	/** Os testes que conferem o registro do token na subida (sem a ajuda deste setup) devolvem false. */
	protected boolean registrarTokenNoLog() {
		return true;
	}

	/** O token da Central do contexto (para os contextos de token curto ou vazio); o padrão é o sintético. */
	protected String tokenDoContexto() {
		return env.getProperty("assistente.central-token", "");
	}

	@BeforeEach
	void prepararCentral() {
		for (String variavel : List.of("CENTRAL_URL", "CENTRAL_TOKEN", "CENTRAL_NUMERO")) {
			assertThat(System.getenv(variavel)).as(variavel + " no ambiente venceria a propriedade sintética do teste: rode sem ela")
					.isNull();
		}
		String url = env.getProperty("assistente.central.url", "");
		if (!url.isBlank()) {
			assertThat(URI.create(url.strip()).getHost()).as("TRAVA ABSOLUTA: assistente.central.url é só o loopback")
					.isIn("127.0.0.1", "localhost");
		}
		assertThat(URI.create(central.url()).getHost()).as("TRAVA ABSOLUTA: a Central falsa é só o loopback").isEqualTo("127.0.0.1");
		central.zerar();
		// o dono (MEU_NUMERO) escreve para o bot: o bot não pode ser o número do dono
		jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(TELEFONE_DO_BOT, idPrincipal).update();
		evo.instancia(principal(), "open", TELEFONE_DO_BOT + "@s.whatsapp.net");
		logCompleto = new LogCompleto();
		if (registrarTokenNoLog()) {
			TokenNoLog.definirTokenDaCentral(tokenDoContexto());
		}
	}

	@AfterEach
	void conferirCentral() {
		logCompleto.close();
		String token = tokenDoContexto();
		if (token.strip().length() >= 8) {
			String t = token.strip();
			var corpos = new ArrayList<String>();
			claude.pedidos().forEach(p -> corpos.add(p.texto()));
			evo.pedidos().forEach(p -> corpos.add(p.corpo() == null ? "" : p.corpo()));
			for (String c : corpos) {
				assertThat(c).as("token da Central em corpo enviado à Anthropic/Evolution (garantia 5)").doesNotContain(t);
			}
			assertThat(log.tudo()).as("token da Central no log cru (garantia 5)").doesNotContain(t);
			assertThat(logCompleto.tudo()).as("token da Central no log do console, com o DEBUG do org.apache.hc (garantia 5)")
					.doesNotContain(t);
		}
	}

	// --- dados ---

	/** Um mensagemId único por teste: a memória do desfazer-último mora num mapa do processo, que os testes não zeram. */
	protected static String mid(String base) {
		return base + "-" + SEQUENCIA.incrementAndGet();
	}

	protected long agenteCentral() {
		return agenteCom(SONNET, "[\"central\"]");
	}

	/** A conversa sem destino (como o conv() do Python) no número principal; devolve os dados que o executor recebe. */
	protected synchronized DadosDaConversa conv(String jid) {
		Long id = jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(idPrincipal, jid).query(Long.class)
				.optional().orElse(null);
		if (id == null) {
			id = conversa(idPrincipal, jid, jid.endsWith("@g.us") ? "grupo" : "individual", 1, null, null, 0, null);
		}
		return DadosDaConversa.de(conversaDe(id));
	}

	protected DadosDaConversa convDoDono() {
		return conv(DONO);
	}

	/** A conversa do jid no número dado (para o dono falando por outro número do bot). */
	protected synchronized DadosDaConversa convNoNumero(long numeroId, String jid) {
		Long id = jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query(Long.class)
				.optional().orElse(null);
		if (id == null) {
			id = conversa(numeroId, jid, "individual", 1, null, null, 0, null);
		}
		return DadosDaConversa.de(conversaDe(id));
	}

	// --- execução direta (o ExecutorDeFerramenta, como o f(conversa, **entrada) do Python) ---

	protected static JsonNode arvore(Object valor) {
		return ServidorLoopback.JSON.valueToTree(valor);
	}

	/** Roda o executor da ferramenta; lança o que ele lançar. */
	protected String exec(String nome, DadosDaConversa conversa, Map<String, Object> argumentos) throws Exception {
		return exec(nome, conversa, arvore(argumentos));
	}

	protected String exec(String nome, DadosDaConversa conversa, JsonNode argumentos) throws Exception {
		assertThat(centralDoCerebro).as("bean da Central").isNotNull();
		ExecutorDeFerramenta executor = centralDoCerebro.executores().get(nome);
		assertThat(executor).as("executor de " + nome).isNotNull();
		return executor.executar(conversa, argumentos);
	}

	protected String exec(String nome, Map<String, Object> argumentos) throws Exception {
		return exec(nome, convDoDono(), argumentos);
	}

	protected String exec(String nome) throws Exception {
		return exec(nome, convDoDono(), entrada());
	}

	/** O que o executor lança (o teste falha se ele devolver). */
	protected Exception falha(String nome, DadosDaConversa conversa, Map<String, Object> argumentos) {
		try {
			String saida = exec(nome, conversa, argumentos);
			throw new AssertionError(nome + " devolveu " + abreviar(saida) + " em vez de falhar");
		}
		catch (AssertionError erro) {
			throw erro;
		}
		catch (Exception esperada) {
			return esperada;
		}
	}

	protected Exception falha(String nome, Map<String, Object> argumentos) {
		return falha(nome, convDoDono(), argumentos);
	}

	protected static String abreviar(String s) {
		return s == null ? "null" : s.length() > 300 ? s.substring(0, 300) + "..." : s;
	}

	protected static boolean ehIncerto(Throwable e) {
		return e.getClass().getSimpleName().equals("ErroIncerto");
	}

	protected static boolean ehErroCentral(Throwable e) {
		for (Class<?> c = e.getClass(); c != null; c = c.getSuperclass()) {
			if (c.getSimpleName().equals("ErroCentral")) {
				return true;
			}
		}
		return false;
	}

	/** Um passo dentro de um turno: pode devolver o texto ou lançar. */
	@FunctionalInterface
	protected interface Passo {

		String executar() throws Exception;
	}

	/** Roda os passos em sequência dentro de um turno (iniciar/encerrar); devolve o texto ou a exceção de cada um. */
	protected List<Object> emTurno(String mensagemId, Passo... passos) {
		var saidas = new ArrayList<Object>();
		Object marcador = centralDoCerebro.iniciarTurno(mensagemId);
		try {
			for (Passo p : passos) {
				try {
					saidas.add(p.executar());
				}
				catch (Exception erro) {
					saidas.add(erro);
				}
			}
		}
		finally {
			centralDoCerebro.encerrarTurno(marcador);
		}
		return saidas;
	}

	protected Passo lancar() {
		return lancar(Map.of());
	}

	/** central_lancar com os argumentos padrão e os extras (que valem sobre eles). */
	protected Passo lancar(Map<String, Object> extra) {
		return () -> {
			var a = args("central_lancar");
			a.putAll(extra);
			return exec("central_lancar", a);
		};
	}

	protected Passo desfazer() {
		return () -> exec("central_desfazer");
	}

	protected static Map<String, Object> com(Map<String, Object> base, Object... pares) {
		var m = new LinkedHashMap<>(base);
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	protected static String texto(Object saidaOuErro) {
		return saidaOuErro instanceof Throwable t ? String.valueOf(t.getMessage()) : (String) saidaOuErro;
	}

	/** O i-esimo pedido que a Central recebeu (falha com mensagem clara, e nao com IndexOutOfBounds, se ele nunca chegou). */
	protected CentralFalsa.Pedido pedido(int i) {
		assertThat(central.pedidos()).as("pedidos que chegaram a Central (esperava ao menos %s)", i + 1).hasSizeGreaterThan(i);
		return central.pedidos().get(i);
	}

	protected CentralFalsa.Pedido primeiroPedido() {
		return pedido(0);
	}

	protected CentralFalsa.Pedido ultimoPedido() {
		assertThat(central.pedidos()).as("nenhum pedido chegou a Central").isNotEmpty();
		return central.pedidos().getLast();
	}

	/** Quantos pedidos a Central falsa recebeu. */
	protected int pedidosNaCentral() {
		return central.pedidos().size();
	}

	protected void semPedidos() {
		assertThat(central.pedidos()).as("nenhum pedido pode ter saído para a Central").isEmpty();
	}

	// --- pelo laço do agente (webhook -> cérebro -> Anthropic falsa) ---

	/** Uma chamada que o modelo pede, em ordem, uma por volta. */
	protected record Chamada(String nome, Map<String, Object> entrada) {
	}

	protected static Chamada chamada(String nome, Map<String, Object> entrada) {
		return new Chamada(nome, entrada);
	}

	/**
	 * Põe o agente com {@code central} na conversa do jid (no principal), roteiriza as chamadas (uma por volta) e o texto final
	 * "pronto", manda uma mensagem de webhook com o id dado e espera a resposta sair. Devolve os tool_result do último pedido
	 * à Anthropic, na ordem.
	 */
	protected List<JsonNode> rodarPelaConversa(String jid, String mensagemId, Chamada... chamadas) {
		Long existente = jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(idPrincipal, jid)
				.query(Long.class).optional().orElse(null);
		boolean grupo = jid.endsWith("@g.us");
		if (existente == null) {
			// em grupo o bot so responde com responder_sempre (ou mencionado): o teste quer a resposta sempre
			conversa(idPrincipal, jid, grupo ? "grupo" : "individual", 1, "AGENTE", agenteCentral(), grupo ? 1 : 0, null);
		}
		else {
			jdbc.sql("UPDATE conversa SET destino_tipo = 'AGENTE', destino_id = ? WHERE id = ?").params(agenteCentral(), existente)
					.update();
		}
		var respostas = new ArrayList<Resposta>();
		for (int i = 0; i < chamadas.length; i++) {
			respostas.add(Resposta.ferramenta("tu_" + i, chamadas[i].nome(), chamadas[i].entrada()));
		}
		respostas.add(Resposta.texto("pronto"));
		claude.roteiro(SONNET, respostas.toArray(new Resposta[0]));
		var mensagem = msg(jid, mensagemId).texto("oi");
		if (grupo) {
			mensagem.participant(MEMBRO);
		}
		falarMsg(mensagem);
		return resultadosDaUltimaVolta();
	}

	protected List<JsonNode> resultadosDaUltimaVolta() {
		var pedidos = claude.doAgente();
		assertThat(pedidos).as("pedidos ao modelo").isNotEmpty();
		var lista = new ArrayList<JsonNode>();
		for (JsonNode m : mensagensDe(pedidos.getLast())) {
			if ("user".equals(m.path("role").asString()) && m.path("content").isArray()) {
				for (JsonNode b : m.path("content")) {
					if ("tool_result".equals(b.path("type").asString())) {
						lista.add(b);
					}
				}
			}
		}
		return lista;
	}

	protected static String conteudo(JsonNode resultado) {
		return resultado.path("content").asString();
	}

	protected static boolean ehErro(JsonNode resultado) {
		return resultado.path("is_error").asBoolean();
	}

	/** Os nomes de ferramenta oferecidos ao modelo no primeiro pedido do agente. */
	protected List<String> oferecidas() {
		return nomesDasTools(claude.doAgente().getFirst());
	}

	protected static List<String> soCentral(List<String> nomes) {
		return nomes.stream().filter(NOMES::contains).toList();
	}

	protected void avancarMonotonico(Duration d) {
		relogio.monotonico().avancar(d);
	}
}
