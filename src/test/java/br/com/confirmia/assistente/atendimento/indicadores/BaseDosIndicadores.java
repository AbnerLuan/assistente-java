package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;

import br.com.confirmia.assistente.atendimento.painel.BaseDoPainelDoAtendimento;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 15 (indicadores, sugestoes e custos do ATENDIMENTO): a BaseDoPainelDoAtendimento da 14 com o relogio na
 * sexta 16/10/2026 14:30 (America/Sao_Paulo, o INICIO da fixture {@code atend} do Python) e os ajudantes {@code conv}, {@code msg},
 * {@code ped}, {@code evento} e {@code cfg} da D15, que semeiam direto no banco (como os de test_spec14_indicadores.py). Todo teste
 * termina com zero pedidos as falsas da Anthropic (a base da 14 confere) e nada vai ao WhatsApp. Dado sintetico: jids 5542999990NNN.
 */
public abstract class BaseDosIndicadores extends BaseDoPainelDoAtendimento {

	protected static final String IND = "/indicadores";
	protected static final String SR = "/indicadores/sem-resposta";
	protected static final String CSV = "/indicadores.csv";
	protected static final String SUG = "/sugestoes";
	protected static final String J1 = "5542999990001@s.whatsapp.net";
	protected static final String J2 = "5542999990002@s.whatsapp.net";
	protected static final String J3 = "5542999990003@s.whatsapp.net";
	protected static final String J4 = "5542999990004@s.whatsapp.net";
	protected static final String HORARIO_COMERCIAL = "{\"seg\":[[\"08:00\",\"12:00\"]],\"ter\":[[\"08:00\",\"12:00\"]],"
			+ "\"qua\":[[\"08:00\",\"12:00\"]],\"qui\":[[\"08:00\",\"12:00\"]],\"sex\":[[\"08:00\",\"12:00\"]]}";

	private static final AtomicInteger SEQ = new AtomicInteger();

	@org.junit.jupiter.api.AfterEach
	void restaurarZonaDoRelogio() {
		relogio.restaurarZona();
	}

	@BeforeEach
	void sextaAs1430() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0));
	}

	/**
	 * O token do dono e emitido pelo relogio do teste antes de a base mover o relogio para a sexta 16/10 (e os testes de virada o
	 * movem de novo): a cada chamada com ele, emite um novo no instante atual, senao viraria 401.
	 */
	@Override
	protected Resp http(String metodo, String url, String token, byte[] corpo) {
		return super.http(metodo, url, token != null && token.equals(tokenDoDono) ? tokenDoDono() : token, corpo);
	}

	// --- HTTP ---

	/** O caminho com a query, os valores em UTF-8 e com %20/%2B (pares nome, valor; valor nulo some). */
	protected static String url(String caminho, String... pares) {
		var q = new ArrayList<String>();
		for (int i = 0; i < pares.length; i += 2) {
			if (pares[i + 1] != null) {
				q.add(pares[i] + "=" + URLEncoder.encode(pares[i + 1], StandardCharsets.UTF_8).replace("+", "%20"));
			}
		}
		return q.isEmpty() ? caminho : caminho + "?" + String.join("&", q);
	}

	protected Resp obter(String caminho, String... pares) {
		return get(url(caminho, pares));
	}

	/** GET que tem de dar 200, devolvendo o JSON. */
	protected JsonNode ok(String caminho, String... pares) {
		var r = obter(caminho, pares);
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		return r.json();
	}

	protected JsonNode ind(String desde, String ate, String... extras) {
		var todos = new ArrayList<String>(List.of("desde", desde, "ate", ate));
		todos.addAll(List.of(extras));
		return ok(IND, todos.toArray(String[]::new));
	}

	protected Resp indResp(String desde, String ate, String... extras) {
		var todos = new ArrayList<String>(List.of("desde", desde, "ate", ate));
		todos.addAll(List.of(extras));
		return obter(IND, todos.toArray(String[]::new));
	}

	protected Resp csv(String desde, String ate, String... extras) {
		var todos = new ArrayList<String>(List.of("desde", desde, "ate", ate));
		todos.addAll(List.of(extras));
		return obter(CSV, todos.toArray(String[]::new));
	}

	protected String csvTexto(String desde, String ate, String... extras) {
		var r = csv(desde, ate, extras);
		assertThat(r.status()).isEqualTo(200);
		String t = new String(r.bytes(), StandardCharsets.UTF_8);
		return t.startsWith("\uFEFF") ? t.substring(1) : t;
	}

	// --- dados (D15) ---

	protected long conv(long numeroId, String jid) {
		return conv(numeroId, jid, "2026-10-01T08:00:00", "ia", "Cliente");
	}

	protected long conv(long numeroId, String jid, String criada) {
		return conv(numeroId, jid, criada, "ia", "Cliente");
	}

	/** Conversa do modulo com a linha de estado; {@code colunas} (nome, valor, ...) vao para atendimento_conversa. */
	protected long conv(long numeroId, String jid, String criada, String estadoInicial, String apelido, Object... colunas) {
		long id = semearConversa(numeroId, jid, apelido, estadoInicial);
		jdbc.sql("UPDATE conversa SET criada_em = ? WHERE id = ?").params(criada, id).update();
		for (int i = 0; i < colunas.length; i += 2) {
			jdbc.sql("UPDATE atendimento_conversa SET " + colunas[i] + " = ? WHERE conversa_id = ?").params(colunas[i + 1], id).update();
		}
		return id;
	}

	protected long msg(long conversaId, String papel, String em) {
		return msg(conversaId, papel, em, "oi");
	}

	protected long msg(long conversaId, String papel, String em, String conteudo) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), "
				+ "?, ?, ?)").params(conversaId, conversaId, papel, conteudo, em).update();
		return jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
	}

	/** O ped(...) do Python: pedido real concluido por padrao, com os mesmos nomes de coluna. */
	protected final class Ped {

		final long conversaId;
		final String em;
		String acao = "responder";
		Long ultima;
		String modo = "real";
		String erro;
		Long duracao;
		String descartada;
		boolean concluido = true;
		String avaliacao;
		String mensagensJson;
		String motivo;
		String mensagemCliente;
		Long novasAPartirDe;
		String provedor = "empresa";
		Integer httpStatus;
		String respostaAtendente;
		String respondidaEm;

		public Ped(long conversaId, String em) {
			this.conversaId = conversaId;
			this.em = em;
		}

		public Ped acao(String v) {
			acao = v;
			return this;
		}

		public Ped ultima(Long v) {
			ultima = v;
			return this;
		}

		public Ped sombra() {
			modo = "sombra";
			return this;
		}

		public Ped erro(String v) {
			erro = v;
			return this;
		}

		public Ped duracao(long v) {
			duracao = v;
			return this;
		}

		public Ped descartada(String v) {
			descartada = v;
			return this;
		}

		public Ped aberto() {
			concluido = false;
			return this;
		}

		public Ped avaliacao(String v) {
			avaliacao = v;
			return this;
		}

		public Ped mensagens(String json) {
			mensagensJson = json;
			return this;
		}

		public Ped motivo(String v) {
			motivo = v;
			return this;
		}

		public Ped mensagemCliente(String v) {
			mensagemCliente = v;
			return this;
		}

		public Ped novasAPartirDe(Long v) {
			novasAPartirDe = v;
			return this;
		}

		public Ped provedor(String v) {
			provedor = v;
			return this;
		}

		public Ped http(int v) {
			httpStatus = v;
			return this;
		}

		public Ped resposta(String atendente, String em) {
			respostaAtendente = atendente;
			respondidaEm = em;
			return this;
		}

		public long salvar() {
			jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
					+ "concluido_em, duracao_ms, http_status, acao, mensagens_json, motivo, mensagem_cliente, erro, descartada_motivo, "
					+ "resposta_atendente, respondida_em, avaliacao, provedor) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
				.params("p-" + SEQ.incrementAndGet() + "-" + System.nanoTime(), conversaId, modo, ultima, novasAPartirDe, em,
						concluido ? em : null, duracao, httpStatus, acao, mensagensJson, motivo, mensagemCliente, erro, descartada,
						respostaAtendente, respondidaEm, avaliacao, provedor)
				.update();
			return jdbc.sql("SELECT max(id) FROM atendimento_pedido").query(Long.class).single();
		}
	}

	protected Ped ped(long conversaId, String em) {
		return new Ped(conversaId, em);
	}

	protected long ped(long conversaId, String em, Long ultima) {
		return ped(conversaId, em).ultima(ultima).salvar();
	}

	/** Evento estado_alterado para humano (origem ia por padrao). */
	protected void evento(long conversaId, String em, String origem) {
		evento(conversaId, em, "humano", origem, "ia", "estado_alterado", "{}");
	}

	protected void evento(long conversaId, String em, String origem, String dadosJson) {
		evento(conversaId, em, "humano", origem, "ia", "estado_alterado", dadosJson);
	}

	protected void evento(long conversaId, String em, String para, String origem, String de, String tipo, String dadosJson) {
		semearEvento(conversaId, tipo, de, para, origem, dadosJson, em);
	}

	/** UPDATE em atendimento_config, criando a linha se nao houver (o config(...) do Python). */
	protected void cfg(long numeroId, Object... colunas) {
		jdbc.sql("INSERT OR IGNORE INTO atendimento_config (numero_id, atualizado_em) VALUES (?, '2026-10-01T00:00:00')").param(numeroId)
			.update();
		for (int i = 0; i < colunas.length; i += 2) {
			jdbc.sql("UPDATE atendimento_config SET " + colunas[i] + " = ? WHERE numero_id = ?").params(colunas[i + 1], numeroId).update();
		}
	}

	protected static String tempo(Double mediana, Double p90, int amostras) {
		return "{\"mediana_s\":" + (mediana == null ? "null" : mediana) + ",\"p90_s\":" + (p90 == null ? "null" : p90) + ",\"amostras\":"
				+ amostras + "}";
	}

	/** O cenario calculado a mao de test_spec14_indicadores.py::montar_cenario (periodo 12 a 14/10, numero A). */
	protected Map<String, Long> montarCenario() {
		cfg(numA, "horario_json", HORARIO_COMERCIAL, "fuso", "Etc/GMT+3");
		jdbc.sql("UPDATE numero SET status = 'conectado' WHERE id = ?").param(numA).update();
		long c1 = conv(numA, J1, "2026-10-12T08:00:00");
		msg(c1, "user", "2026-10-12T09:00:00");
		long m2 = msg(c1, "user", "2026-10-12T09:00:30");
		ped(c1, "2026-10-12T09:00:40").ultima(m2).duracao(1000).salvar();
		msg(c1, "assistant", "2026-10-12T09:01:00");
		long m4 = msg(c1, "user", "2026-10-12T10:00:00");
		ped(c1, "2026-10-12T10:00:10").ultima(m4).duracao(3000).descartada("cliente_escreveu").salvar();
		msg(c1, "assistant", "2026-10-12T10:00:20");
		ped(c1, "2026-10-12T11:00:00").sombra().ultima(m4).avaliacao("boa").salvar();
		ped(c1, "2026-10-12T11:01:00").sombra().ultima(m4).avaliacao("ruim").salvar();

		long c2 = conv(numA, J2, "2026-10-01T08:00:00");
		msg(c2, "user", "2026-10-10T08:00:00");
		msg(c2, "assistant", "2026-10-10T08:02:00");
		long n1 = msg(c2, "user", "2026-10-13T11:00:00");
		ped(c2, "2026-10-13T11:00:05").acao("transferir").ultima(n1).duracao(2000).descartada("enviando").salvar();
		msg(c2, "assistant", "2026-10-13T11:00:10", "Vou chamar um atendente");
		evento(c2, "2026-10-13T11:00:15", "ia", "{\"motivo\": \"quer falar com gente\"}");
		msg(c2, "atendente", "2026-10-13T11:05:15");
		msg(c2, "user", "2026-10-13T11:10:00");
		msg(c2, "atendente", "2026-10-13T11:12:00");

		long c3 = conv(numA, J3, "2026-10-14T09:00:00");
		long k1 = msg(c3, "user", "2026-10-14T15:00:00");
		ped(c3, "2026-10-14T15:00:10").acao(null).ultima(k1).erro("timeout").duracao(5000).salvar();

		long c4 = conv(numA, J4, "2026-10-14T10:00:00");
		long j1 = msg(c4, "user", "2026-10-14T16:00:00");
		ped(c4, "2026-10-14T16:00:10").acao("nao_responder").ultima(j1).duracao(500).salvar();
		return Map.of("c1", c1, "c2", c2, "c3", c3, "c4", c4);
	}

	protected List<String> apelidosDosNumeros() {
		return jdbc.sql("SELECT apelido FROM numero ORDER BY id").query(String.class).list();
	}

	/** Um fixture de src/test/resources/indicadores (gerado no oraculo Python, commit 2615734), em UTF-8 e sem tocar nos bytes. */
	protected static String recurso(String nome) {
		try (var in = BaseDosIndicadores.class.getResourceAsStream("/indicadores/" + nome)) {
			assertThat(in).as(nome).isNotNull();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/** O "numeros" da resposta: todos os numeros do banco, na ordem do id, no texto do json.dumps do Python. */
	protected String numerosJson() {
		var l = new ArrayList<String>();
		for (var n : jdbc.sql("SELECT id, apelido FROM numero ORDER BY id").query().listOfRows()) {
			l.add("{\"numero_id\":" + n.get("id") + ",\"apelido\":\"" + n.get("apelido") + "\"}");
		}
		return "[" + String.join(",", l) + "]";
	}

	/** Troca os marcadores dos fixtures (@A@, @B@, @NUMEROS@, @P1@..., @C1@...) pelos ids reais deste teste. */
	protected String comIds(String modelo, Map<String, Object> ids) {
		String r = modelo.replace("@A@", String.valueOf(numA)).replace("@B@", String.valueOf(numB)).replace("@NUMEROS@", numerosJson());
		for (var e : ids.entrySet()) {
			r = r.replace("@" + e.getKey() + "@", String.valueOf(e.getValue()));
		}
		return r;
	}
}
