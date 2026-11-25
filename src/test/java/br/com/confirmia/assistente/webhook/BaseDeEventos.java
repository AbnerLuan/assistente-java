package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.numeros.NumerosComEvolution;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes do receptor (spec 03) que a QA2 escreveu: HTTP por MockMvc, banco por SQL, e os doubles
 * {@code @Primary} de {@link TratadorDeMensagem} e {@link ProcessadorDoAtendimento}, que gravam o que receberam e
 * contam chamadas de forma thread-safe. O processamento é em segundo plano: quem confere "não aconteceu" usa
 * {@link #esperarQuieto()}, que entrega um evento-sentinela e dá um prazo curto de assentamento.
 */
@Import(BaseDeEventos.Duplos.class)
public abstract class BaseDeEventos extends NumerosComEvolution {

	public static final String AGORA = "2026-10-12T10:00:00";
	public static final String JID_A = "5500000000011@s.whatsapp.net";
	public static final String JID_B = "5500000000012@s.whatsapp.net";
	public static final String JID_C = "5500000000013@s.whatsapp.net";
	public static final String GRUPO = "120363000000000001@g.us";
	public static final String LID_A = "100000000000001@lid";
	public static final String SENTINELA = "5500000000099@s.whatsapp.net";
	protected static final Duration PRAZO = Duration.ofSeconds(10);

	/** Grava o que recebeu; thread-safe. */
	public static class TratadorEspiao implements TratadorDeMensagem {
		private final List<MensagemRecebida> recebidas = new CopyOnWriteArrayList<>();
		private final AtomicInteger chamadas = new AtomicInteger();

		@Override
		public void tratar(MensagemRecebida m) {
			recebidas.add(m);
			chamadas.incrementAndGet();
		}

		public List<MensagemRecebida> recebidas() {
			return new ArrayList<>(recebidas);
		}

		public int chamadas() {
			return chamadas.get();
		}

		public void zerar() {
			recebidas.clear();
			chamadas.set(0);
		}

		public void descartar(String waMsgId) {
			if (recebidas.removeIf(m -> waMsgId.equals(m.waMsgId()))) {
				chamadas.decrementAndGet();
			}
		}
	}

	/** Idem, para o ATENDIMENTO. */
	public static class AtendimentoEspiao implements ProcessadorDoAtendimento {
		private final List<MensagemRecebida> recebidas = new CopyOnWriteArrayList<>();
		private final AtomicInteger chamadas = new AtomicInteger();

		@Override
		public void processar(MensagemRecebida m) {
			recebidas.add(m);
			chamadas.incrementAndGet();
		}

		public List<MensagemRecebida> recebidas() {
			return new ArrayList<>(recebidas);
		}

		public int chamadas() {
			return chamadas.get();
		}

		public void zerar() {
			recebidas.clear();
			chamadas.set(0);
		}

		public void descartar(String waMsgId) {
			if (recebidas.removeIf(m -> waMsgId.equals(m.waMsgId()))) {
				chamadas.decrementAndGet();
			}
		}
	}

	@TestConfiguration
	static class Duplos {
		@Bean
		@Primary
		TratadorEspiao tratadorEspiao() {
			return new TratadorEspiao();
		}

		@Bean
		@Primary
		AtendimentoEspiao atendimentoEspiao() {
			return new AtendimentoEspiao();
		}
	}

	@Autowired
	protected TratadorEspiao tratador;
	@Autowired
	protected AtendimentoEspiao atendimento;

	@BeforeEach
	void zerarDuplos() {
		tratador.zerar();
		atendimento.zerar();
	}

	// --- eventos ---

	protected static String urlDoWebhook(String instancia) {
		return "/webhook/evolution/" + instancia + "/" + TOKEN_DO_WEBHOOK.get(instancia);
	}

	/** messages.upsert com o key.id dado (null = sem o campo). */
	protected static Map<String, Object> upsert(String instancia, String jid, String msgId, boolean deMim) {
		var key = new LinkedHashMap<String, Object>();
		key.put("remoteJid", jid);
		key.put("fromMe", deMim);
		if (msgId != null) {
			key.put("id", msgId);
		}
		var data = new LinkedHashMap<String, Object>();
		data.put("key", key);
		data.put("pushName", "Fulano");
		data.put("message", Map.of("conversation", "oi"));
		data.put("messageType", "conversation");
		var evento = new LinkedHashMap<String, Object>();
		evento.put("event", "messages.upsert");
		evento.put("instance", instancia);
		evento.put("data", data);
		return evento;
	}

	protected static Map<String, Object> upsert(String instancia, String jid, String msgId) {
		return upsert(instancia, jid, msgId, false);
	}

	@SuppressWarnings("unchecked")
	protected static Map<String, Object> chave(Map<String, Object> evento) {
		return (Map<String, Object>) ((Map<String, Object>) evento.get("data")).get("key");
	}

	protected static Map<String, Object> connectionUpdate(String instancia, Object data) {
		var evento = new LinkedHashMap<String, Object>();
		evento.put("event", "connection.update");
		evento.put("instance", instancia);
		evento.put("data", data);
		return evento;
	}

	protected MvcResult postar(String instancia, Object evento) {
		String corpo = evento instanceof String s ? s : JSON.writeValueAsString(evento);
		var r = chamar(MockMvcRequestBuilders.post(urlDoWebhook(instancia)).contentType(MediaType.APPLICATION_JSON)
				.content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertThat(status(r)).as("POST webhook: " + texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
		return r;
	}

	protected MvcResult postar(Object evento) {
		return postar(principal(), evento);
	}

	// --- espera ---

	/**
	 * Espera o processamento em segundo plano assentar: entrega uma mensagem-sentinela (de uma conversa própria no
	 * PESSOAL) ao tratador ou ao processador e dá um prazo curto, para o que veio antes terminar. A sentinela sai
	 * das contagens no fim.
	 */
	protected void esperarQuieto() {
		String id = "sentinela-" + System.nanoTime();
		postar(upsert(principal(), SENTINELA, id));
		Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> entregas().stream().anyMatch(m -> id.equals(m.waMsgId())));
		// quem ainda estivesse a caminho já teve a janela do assentamento
		Awaitility.await().pollInSameThread().pollDelay(Duration.ofMillis(300)).atMost(PRAZO).until(() -> true);
		if (atendimento()) {
			atendimento.descartar(id);
		}
		else {
			tratador.descartar(id);
		}
	}

	@BeforeEach
	void semearSentinela() {
		if (!atendimento()) {
			semearConversa(idDoPrincipal, SENTINELA);
		}
	}

	private List<MensagemRecebida> entregas() {
		return atendimento() ? atendimento.recebidas() : tratador.recebidas();
	}

	/** Espera n entregas (total) ao tratador ou ao processador. */
	protected void esperarEntregas(int n) {
		Awaitility.await().pollInSameThread().atMost(PRAZO).until(() -> entregas().size() >= n);
	}

	protected List<MensagemRecebida> recebidas() {
		return entregas();
	}

	protected int totalDeEntregas() {
		return atendimento() ? atendimento.chamadas() : tratador.chamadas();
	}

	// --- banco ---

	protected int eventosGravados() {
		return jdbc.sql("SELECT count(*) FROM webhook_evento WHERE wa_msg_id NOT LIKE 'sentinela-%'").query(Integer.class).single();
	}

	protected int eventosGravados(long numeroId, String waMsgId) {
		return jdbc.sql("SELECT count(*) FROM webhook_evento WHERE numero_id = ? AND wa_msg_id = ? AND wa_msg_id NOT LIKE 'sentinela-%'")
				.params(numeroId, waMsgId).query(Integer.class).single();
	}

	protected int contarConversas() {
		return jdbc.sql("SELECT count(*) FROM conversa WHERE jid <> '" + SENTINELA + "'").query(Integer.class).single();
	}

	protected int contarConversas(long numeroId, String jid) {
		return jdbc.sql("SELECT count(*) FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
				.query(Integer.class).single();
	}

	protected long semearGrupo(long numeroId, String jid) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (?, ?, 'grupo', '2026-10-01T00:00:00')")
				.params(numeroId, jid).update();
		return jdbc.sql("SELECT max(id) FROM conversa").query(Long.class).single();
	}

	protected static JsonNode json(String texto) {
		return JSON.readTree(texto);
	}
}
