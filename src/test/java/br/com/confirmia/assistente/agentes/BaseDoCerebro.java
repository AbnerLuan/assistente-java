package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.agentes.ServidorLoopback.Pedido;
import br.com.confirmia.assistente.canal.BaseComEvolution;
import br.com.confirmia.assistente.nucleo.TesteBase;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 10 (cérebro do PESSOAL). O cérebro, o serviço e o transcritor são os REAIS; tudo o que sai da JVM
 * vai para servidores falsos no loopback: Evolution ({@link EvolutionFalsa}), Anthropic ({@link AnthropicFalsa}), serviço do
 * cliente ({@link ServicoDoCerebro}) e transcritor ({@link TranscritorFalso}). A {@link Espera} é de teste (não dorme).
 *
 * <p>
 * CA10.17 em todo teste: no AfterEach, nenhum segredo sintético aparece em corpo de pedido à Anthropic, em corpo enviado à
 * Evolution ou ao serviço, nem em linha de log; a chave da Anthropic só vale no cabeçalho x-api-key.
 */
@Import(BaseDoCerebro.Duplos.class)
public abstract class BaseDoCerebro extends BaseComEvolution {

	@TestConfiguration
	public static class Duplos {

		@Bean
		@Primary
		EsperaDeTeste esperaDeTeste() {
			return new EsperaDeTeste();
		}
	}

	protected static final String[] DIAS = { "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira",
			"sábado", "domingo" };
	protected static final String TRES = "[\"web_search\",\"lembretes\",\"historico\"]";
	protected static final String SONNET = "claude-sonnet-5";

	/**
	 * A URL do transcritor que um teste-filho quer no lugar da falsa (porta fechada, vazia). O Spring chama os métodos
	 * {@code @DynamicPropertySource} do filho ANTES dos do pai, e o pai, registrando a mesma chave depois, vencia: o filho então
	 * nunca valia. O filho chama {@link #sobrescreverUrlDoTranscritor} no seu método; o do pai, que roda em seguida, a captura e
	 * limpa, para não vazar para o contexto de outra classe.
	 */
	private static String urlDoTranscritorDoFilho;

	protected static void sobrescreverUrlDoTranscritor(String url) {
		urlDoTranscritorDoFilho = url;
	}

	/** O mesmo para a URL da Anthropic (porta fechada do loopback). */
	private static String urlDaAnthropicDoFilho;

	protected static void sobrescreverUrlDaAnthropic(String url) {
		urlDaAnthropicDoFilho = url;
	}

	@DynamicPropertySource
	static void falsosDoCerebro(DynamicPropertyRegistry registro) {
		String doFilho = urlDoTranscritorDoFilho;
		urlDoTranscritorDoFilho = null;
		String anthropicDoFilho = urlDaAnthropicDoFilho;
		urlDaAnthropicDoFilho = null;
		registro.add("assistente.anthropic.url", () -> anthropicDoFilho != null ? anthropicDoFilho : AnthropicFalsa.compartilhada().url());
		registro.add("assistente.anthropic-api-key", () -> AnthropicFalsa.CHAVE);
		registro.add("assistente.anthropic.timeout", () -> "1s");
		registro.add("assistente.transcritor.url", () -> doFilho != null ? doFilho : TranscritorFalso.compartilhado().url());
		registro.add("assistente.transcritor.timeout", () -> "2s");
	}

	@Autowired
	protected EsperaDeTeste espera;
	/** Ausente no ATENDIMENTO (o cérebro do PESSOAL não existe lá): os testes desse perfil não esperam tarefas. */
	@Autowired(required = false)
	protected TarefasDepoisDaMensagem tarefas;
	protected final AnthropicFalsa claude = AnthropicFalsa.compartilhada();
	protected final ServicoDoCerebro servico = ServicoDoCerebro.compartilhado();
	protected final TranscritorFalso transcritor = TranscritorFalso.compartilhado();

	@BeforeEach
	void zerarOsFalsosDoCerebro() {
		assertThat(System.getenv("ANTHROPIC_API_KEY")).as("ANTHROPIC_API_KEY no ambiente venceria a chave sintética do teste (o Segredos lê a "
				+ "variável antes da propriedade): rode sem ela").isNull();
		assertThat(java.net.URI.create(claude.url()).getHost()).as("TRAVA ABSOLUTA: Anthropic só no loopback")
			.isEqualTo("127.0.0.1");
		assertThat(java.net.URI.create(env.getProperty("assistente.anthropic.url")).getHost())
			.as("TRAVA ABSOLUTA: assistente.anthropic.url é só o loopback").isIn("127.0.0.1", "localhost");
		String urlDoTranscritor = env.getProperty("assistente.transcritor.url", "");
		if (!urlDoTranscritor.isBlank()) {
			assertThat(java.net.URI.create(urlDoTranscritor).getHost())
				.as("TRAVA ABSOLUTA: assistente.transcritor.url é só o loopback (ou vazia)").isIn("127.0.0.1", "localhost");
		}
		claude.zerar();
		servico.zerar();
		transcritor.zerar();
		espera.zerar();
	}

	@AfterEach
	void conferirOsFalsosDoCerebro() {
		claude.liberarTudo();
		servico.liberar();
		if (tarefas != null) {
			tarefas.aguardar();
		}
		assertThat(claude.semChave()).as("pedidos à Anthropic sem a chave certa").isEmpty();
		assertThat(claude.estranhas()).as("pedidos à Anthropic fora de POST /v1/messages").isEmpty();
		// CA10.17: nenhum segredo em corpo ou log
		var segredos = new ArrayList<>(List.of(AnthropicFalsa.CHAVE, TesteBase.SEGREDO, SEGREDO_DO_WEBHOOK, EvolutionFalsa.CHAVE,
				tokenDoWebhook(principal()), ServicoDoCerebro.SEGREDO_DO_CABECALHO.substring("Bearer ".length()),
				AnthropicFalsa.CORPO_DO_ERRO));
		var corpos = new ArrayList<String>();
		claude.pedidos().forEach(p -> corpos.add(p.texto()));
		evo.pedidos().forEach(p -> corpos.add(p.corpo() == null ? "" : p.corpo()));
		servico.pedidos().forEach(p -> corpos.add(p.texto()));
		for (String segredo : segredos) {
			for (String corpo : corpos) {
				assertThat(corpo).as("segredo em corpo de pedido (CA10.17)").doesNotContain(segredo);
			}
		}
		String tudo = log == null ? "" : log.tudo();
		for (String segredo : segredos) {
			assertThat(tudo).as("segredo no log (CA10.17)").doesNotContain(segredo);
		}
		assertThat(tudo).as("URL do serviço no log (D14)").doesNotContain(servico.hook()).doesNotContain(servico.base());
		for (var p : servico.pedidos()) {
			assertThat(p.header("x-api-key")).as("a chave da Anthropic não vai ao serviço").isNull();
		}
		for (var p : transcritor.pedidos()) {
			assertThat(p.headers().values()).noneMatch(v -> v.contains(AnthropicFalsa.CHAVE));
		}
	}

	// --- dados ---

	protected long agenteCom(String modelo, String ferramentasJson) {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
				+ "VALUES (?, 'PROMPT-DO-AGENTE', ?, ?, 1, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
			.params("Agente Teste " + System.nanoTime(), modelo, ferramentasJson).update();
		return jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
	}

	/** Agente com web_search, lembretes e historico. */
	protected long agenteTres(String modelo) {
		return agenteCom(modelo, TRES);
	}

	protected long conversaCom(String jid, long agenteId) {
		return conversa(idPrincipal, jid, "individual", 1, "AGENTE", agenteId, 0, null);
	}

	protected long grupoCom(String jid, long agenteId, boolean responderSempre) {
		return conversa(idPrincipal, jid, "grupo", 1, "AGENTE", agenteId, responderSempre ? 1 : 0, null);
	}

	protected long servicoEm(String url, String headersJson, int permiteRedeInterna) {
		jdbc.sql("INSERT INTO servico (nome, webhook_url, headers_json, ativo, criado_em, permite_rede_interna) "
				+ "VALUES (?, ?, ?, 1, '2026-10-01T00:00:00', ?)")
			.params("Serviço Teste " + System.nanoTime(), url, headersJson, permiteRedeInterna).update();
		return jdbc.sql("SELECT max(id) FROM servico").query(Long.class).single();
	}

	/** Serviço no loopback, com o cabeçalho secreto do CA10.17. */
	protected long servicoDoCerebro() {
		return servicoEm(servico.hook(), "{\"Authorization\":\"" + ServicoDoCerebro.SEGREDO_DO_CABECALHO + "\",\"X-Um\":\"1\"}",
				1);
	}

	protected long conversaDeServico(String jid, long servicoId) {
		return conversa(idPrincipal, jid, "individual", 1, "SERVICO", servicoId, 0, null);
	}

	protected long mensagem(long conversaId, String papel, String conteudo) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, NULL, NULL, ?, '2026-10-01T09:00:00')")
			.params(conversaId, conversaId, papel, conteudo).update();
		return jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
	}

	/** n pares user/assistant, "u<i>"/"a<i>". */
	protected void semearPares(long conversaId, int n) {
		for (int i = 0; i < n; i++) {
			mensagem(conversaId, "user", "u" + i);
			mensagem(conversaId, "assistant", "a" + i);
		}
	}

	protected List<Map<String, Object>> mensagens(long conversaId) {
		return jdbc.sql("SELECT * FROM mensagem WHERE conversa_id = ? ORDER BY id").param(conversaId).query().listOfRows();
	}

	protected List<String> papeis(long conversaId) {
		return jdbc.sql("SELECT papel FROM mensagem WHERE conversa_id = ? ORDER BY id").param(conversaId).query(String.class)
			.list();
	}

	protected List<Map<String, Object>> usos(long conversaId) {
		return jdbc.sql("SELECT * FROM uso WHERE conversa_id = ? ORDER BY id").param(conversaId).query().listOfRows();
	}

	protected List<Map<String, Object>> usos(long conversaId, String tipo) {
		return jdbc.sql("SELECT * FROM uso WHERE conversa_id = ? AND tipo = ? ORDER BY id").params(conversaId, tipo).query()
			.listOfRows();
	}

	protected List<String> lembretesPendentes(long conversaId) {
		return jdbc.sql("SELECT texto FROM lembrete WHERE conversa_id = ? AND cancelado = 0 AND disparado_em IS NULL "
				+ "ORDER BY disparar_em").param(conversaId).query(String.class).list();
	}

	protected static long num(Object valor) {
		return ((Number) valor).longValue();
	}

	// --- tempo ---

	/** O carimbo do relógio de teste, como o Python: [dia, dd/MM/yyyy HH:mm]. */
	protected String carimbo() {
		LocalDateTime agora = LocalDateTime.ofInstant(relogio.instant(), ZoneId.of("America/Sao_Paulo"));
		return "[" + DIAS[agora.getDayOfWeek().getValue() - 1] + ", "
				+ String.format("%02d/%02d/%04d %02d:%02d", agora.getDayOfMonth(), agora.getMonthValue(), agora.getYear(),
						agora.getHour(), agora.getMinute())
				+ "]";
	}

	/** Relógio na sexta-feira 02/10/2026 10:00 (CA10.9). */
	protected void sextaDezHoras() {
		relogio.definir(LocalDateTime.of(2026, 10, 2, 10, 0));
	}

	/** Um instante futuro em AAAA-MM-DDTHH:MM, pelo relógio de teste. */
	protected String futuro(long minutos) {
		return agoraMais(minutos * 60).substring(0, 16);
	}

	// --- conversa ---

	/** Posta e espera a resposta sair, o lock soltar e as tarefas de fundo acabarem. */
	protected void falarMsg(Msg m) {
		int antes = envios().size();
		postar(m);
		esperarEnvios(antes + 1);
		assentar();
	}

	protected void falar(String jid, String texto) {
		falarMsg(msg(jid).texto(texto));
	}

	protected void assentar() {
		esperarAte(() -> locks.quantos() == 0, 20);
		if (tarefas != null) {
			tarefas.aguardar();
		}
	}

	protected String ultimaResposta() {
		var e = envios();
		return e.isEmpty() ? null : e.getLast().text();
	}

	protected static final String NAO_ENTENDI = "Não consegui entender o áudio. Tenta de novo ou escreve.";

	/** Um áudio de 5 s que o transcritor não consegue transcrever: a resposta da spec 08 e o ERROR, sem Claude e sem gravar. */
	protected void audioQueFalha() {
		evo.midia("bytes-do-audio".getBytes());
		postar(msg(CLIENTE).audio(5));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly(NAO_ENTENDI);
		assertThat(claude.pedidos()).isEmpty();
		assertThat(contar("mensagem", "")).isZero();
		assertThat(log.tem("ERROR", "Falha ao baixar ou transcrever o áudio")).isTrue();
		assertThat(locks.quantos()).isZero();
	}

	protected static final String PROBLEMA = "Deu problema para gerar a resposta. Tenta de novo daqui a pouco.";

	// --- o que a Anthropic falsa recebeu ---

	protected static JsonNode mensagensDe(Pedido p) {
		return p.json().get("messages");
	}

	protected static JsonNode ultimaMensagem(Pedido p) {
		var m = mensagensDe(p);
		return m.get(m.size() - 1);
	}

	/** Os tool_result do último user do pedido. */
	protected static JsonNode resultados(Pedido p) {
		return ultimaMensagem(p).get("content");
	}

	protected static List<String> nomesDasTools(Pedido p) {
		var lista = new ArrayList<String>();
		var tools = p.json().get("tools");
		if (tools != null) {
			tools.forEach(t -> lista.add(t.path("name").asString()));
		}
		return lista;
	}

	protected static Map<String, Object> entrada(Object... paresChaveValor) {
		var m = new java.util.LinkedHashMap<String, Object>();
		for (int i = 0; i < paresChaveValor.length; i += 2) {
			m.put((String) paresChaveValor[i], paresChaveValor[i + 1]);
		}
		return m;
	}

	/** Roteiro de um tool_use e um texto final no modelo; devolve o resultado entregue ao modelo na última chamada do agente (pode ser chamado mais de uma vez no mesmo teste). */
	protected JsonNode resultadoDaFerramenta(String modelo, String nome, Map<String, Object> entrada) {
		claude.roteiro(modelo, AnthropicFalsa.Resposta.ferramenta("toolu_1", nome, entrada),
				AnthropicFalsa.Resposta.texto("feito"));
		falar(CLIENTE, "use a ferramenta");
		var pedidos = claude.doAgente();
		assertThat(pedidos.size()).isGreaterThanOrEqualTo(2);
		return resultados(pedidos.getLast()).get(0);
	}
}
