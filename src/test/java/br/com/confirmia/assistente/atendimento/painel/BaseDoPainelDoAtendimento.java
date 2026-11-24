package br.com.confirmia.assistente.atendimento.painel;

import br.com.confirmia.assistente.base.teste.CategoriaDoErro422;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.atendimento.BaseDoAtendimento;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 14 (rotas do painel do ATENDIMENTO): HTTP por MockMvc com sessao do dono ou de usuario, banco por SQL,
 * Evolution SEMPRE a EvolutionFalsa e a Anthropic falsa so como sentinela (CA14.24: zero POST /v1/messages). Dado sintetico:
 * telefones 55429..., grupos 1203630000000000NN@g.us, chaves UUID v4 fixas, imagens de 40 bytes com os bytes magicos.
 */
public abstract class BaseDoPainelDoAtendimento extends BaseDoAtendimento {

	protected static final String API = "/api/atendimento";
	protected static final String CH1 = "11111111-1111-4111-8111-111111111111";
	protected static final String CH2 = "22222222-2222-4222-8222-222222222222";
	protected static final String CH3 = "33333333-3333-4333-8333-333333333333";
	protected static final byte[] JPEG = com(new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0}, 36);
	protected static final byte[] PNG = com(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'}, 32);
	protected static final byte[] GIF = com("GIF89a".getBytes(StandardCharsets.US_ASCII), 34);
	protected static final byte[] WEBP = com(new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}, 28);
	protected static final String EMOJI = new String(Character.toChars(0x1F600));
	protected static final String FAMILIA = new String(Character.toChars(0x1F468)) + "\u200d" + new String(Character.toChars(0x1F469))
			+ "\u200d" + new String(Character.toChars(0x1F467));
	protected static final String GRUPO_A = "120363000000000011@g.us";
	protected static final String GRUPO_B = "120363000000000012@g.us";

	private static byte[] com(byte[] cabecalho, int resto) {
		byte[] r = new byte[cabecalho.length + resto];
		System.arraycopy(cabecalho, 0, r, 0, cabecalho.length);
		java.util.Arrays.fill(r, cabecalho.length, r.length, (byte) '0');
		return r;
	}

	/** A resposta: status, corpo cru em UTF-8 e cabecalhos. */
	public record Resp(MvcResult r) {

		public int status() {
			return r.getResponse().getStatus();
		}

		public String corpo() {
			return new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
		}

		public byte[] bytes() {
			return r.getResponse().getContentAsByteArray();
		}

		public String cabecalho(String nome) {
			return r.getResponse().getHeader(nome);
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

		public List<String> msgs422() {
			var l = new ArrayList<String>();
			json().path("detail").forEach(e -> l.add(e.path("msg").asString()));
			return l;
		}
	}

	protected String tokenDoDono;

	@BeforeEach
	void prepararPainel() {
		tokenDoDono = tokenDoDono();
		semearEvolutionFalsa();
	}

	private void semearEvolutionFalsa() {
		assertThat(evo.url()).startsWith("http://127.0.0.1:");
	}

	@AfterEach
	void conferirZeroPostNaAnthropic() {
		if (!anthropicPermitida()) {
			assertThat(PonteDasFalsas.anthropicPedidos()).as("CA14.24: zero POST /v1/messages").isZero();
		}
	}

	/** O token do dono vale 1 h pelo relogio do teste: ao avancar o relogio, um novo acompanha (senao viraria 401). */
	@Override
	protected void avancar(long segundos) {
		super.avancar(segundos);
		tokenDoDono = tokenDoDono();
	}

	// --- HTTP ---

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

	protected Resp getComo(String token, String url) {
		return http("GET", API + url, token, (String) null);
	}

	protected Resp post(String url, String corpo) {
		return http("POST", API + url, tokenDoDono, corpo);
	}

	protected Resp put(String url, String corpo) {
		return http("PUT", API + url, tokenDoDono, corpo);
	}

	protected Resp delete(String url) {
		return http("DELETE", API + url, tokenDoDono, (String) null);
	}

	protected Resp enviarMensagem(long conversaId, String chave, String texto) {
		return post("/conversas/" + conversaId + "/mensagens", "{\"chave\":\"" + chave + "\",\"texto\":" + JSON.writeValueAsString(texto) + "}");
	}

	protected Resp estadoPelo(long conversaId, String estado) {
		return post("/conversas/" + conversaId + "/estado", "{\"estado\":\"" + estado + "\"}");
	}

	protected String tokenDe(String login, Map<String, String> permissoes) {
		return tokenDoUsuario(criarUsuario(login, permissoes));
	}

	// --- dados ---

	protected long conversaDoAtendimento(long numeroId, String jid, String estadoInicial, String apelido) {
		return semearConversa(numeroId, jid, apelido, estadoInicial);
	}

	/** Mensagem com wa_msg_id e autor (SQL cru). */
	protected long mensagem(long conversaId, String papel, String conteudo, String criadoEm, String waMsgId) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (?, (SELECT jid FROM conversa "
				+ "WHERE id = ?), ?, ?, ?, ?)").params(conversaId, conversaId, papel, conteudo, criadoEm, waMsgId).update();
		return jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
	}

	protected void bloquearNoBanco(long numeroId, String jid) {
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00')")
				.params(numeroId, jid).update();
	}

	protected void reservar(String chave, long conversaId, long numeroId, String sha, String estadoDaReserva, String criadoEm) {
		jdbc.sql("INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, usuario_id, login, estado, "
				+ "criado_em) VALUES (?, ?, ?, ?, NULL, 'master', ?, ?)").params(chave, conversaId, numeroId, sha, estadoDaReserva, criadoEm)
				.update();
	}

	protected Map<String, Object> reserva(String chave) {
		return jdbc.sql("SELECT * FROM atendimento_envio_painel WHERE chave = ?").param(chave).query().listOfRows().stream()
				.findFirst().orElse(null);
	}

	protected static String sha256(String texto) {
		try {
			var md = java.security.MessageDigest.getInstance("SHA-256");
			var sb = new StringBuilder();
			for (byte b : md.digest(texto.getBytes(StandardCharsets.UTF_8))) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	protected void usoDe(long conversaId, String jid, double custo, String criadoEm) {
		inserirUso(conversaId, jid, custo, criadoEm);
	}

	/** Todas as linhas de uma tabela, ordenadas pela primeira coluna: a comparacao de tabelas inteiras do CA14.19. */
	protected List<Map<String, Object>> tabela(String nome) {
		return jdbc.sql("SELECT * FROM " + nome + " ORDER BY 1, 2").query().listOfRows();
	}

	protected List<Map<String, Object>> auditoriaDoAtendimento() {
		return jdbc.sql("SELECT * FROM painel_auditoria WHERE rota LIKE '/api/atendimento%' ORDER BY id").query().listOfRows();
	}

	protected Map<String, Object> ultimaAuditoria() {
		var l = auditoriaDoAtendimento();
		return l.isEmpty() ? null : l.getLast();
	}

	/** Uma vaga de lock presa depois do teste e vazamento (assert do AfterEach do Python: locks.quantos() == 0). */
	@AfterEach
	void nenhumLockPreso() {
		assentar();
		assertThat(locks.quantos()).as("vaga de lock vazou").isZero();
	}

	protected static Map<String, Object> mapa(Object... kv) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return m;
	}

	protected static Duration seg(long s) {
		return Duration.ofSeconds(s);
	}

	protected List<String> chaves(JsonNode no) {
		var l = new ArrayList<String>();
		no.propertyNames().forEach(l::add);
		return l;
	}
}
