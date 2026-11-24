package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.numeros.NumerosSemEvolution;

/**
 * Base dos testes do caminho PESSOAL do receptor (spec 03, CA03.8 a CA03.11): HTTP por MockMvc, banco por SQL e um
 * {@link TratadorDeMensagem} de teste (@Primary) que registra a ordem das entregas e pode segurar o lock da conversa
 * (latch), de forma thread-safe. Nenhuma rede. O processamento roda em segundo plano: use {@link #esperarAte} e
 * {@link #aquietar} para conferir o que aconteceu (ou não) depois da resposta.
 */
@Import(BaseDaConversa.Duplos.class)
public abstract class BaseDaConversa extends NumerosSemEvolution {

	public static final String TEL1 = "5500000000001"; // principal ("teste")
	public static final String TEL2 = "5500000000002"; // número "b"
	public static final String TEL3 = "5500000000003";
	public static final String JID1 = TEL1 + "@s.whatsapp.net";
	public static final String JID2 = TEL2 + "@s.whatsapp.net";
	public static final String JID3 = TEL3 + "@s.whatsapp.net";
	public static final String CLIENTE = "5500000000010@s.whatsapp.net";
	public static final String TERCEIRO = "5500000000011@s.whatsapp.net";
	public static final String HUMANO = "5500000000012@s.whatsapp.net";
	public static final String GRUPO = "120363000000000001@g.us";
	public static final String LID1 = "100000000000001@lid";
	public static final String LID2 = "100000000000002@lid";
	public static final String SENTINELA = "5500000000099@s.whatsapp.net";

	@Autowired
	protected RegistroDeEntregas registro;
	@Autowired
	protected LocksDeConversa locks;
	private int sequencia;

	@TestConfiguration
	public static class Duplos {

		@Bean
		@Primary
		RegistroDeEntregas tratadorDeTeste() {
			return new RegistroDeEntregas();
		}
	}

	/** O tratador de teste: registra o início e o fim de cada entrega e executa a ação do teste (que pode bloquear). */
	public static class RegistroDeEntregas implements TratadorDeMensagem {

		private final List<MensagemRecebida> iniciadas = new CopyOnWriteArrayList<>();
		private final List<String> eventos = new CopyOnWriteArrayList<>();
		private final ConcurrentHashMap<String, Integer> dentro = new ConcurrentHashMap<>();
		private final ConcurrentHashMap<String, Integer> maximo = new ConcurrentHashMap<>();
		private final List<Retencao> retencoes = new CopyOnWriteArrayList<>();
		private volatile Consumer<MensagemRecebida> acao = m -> {
		};

		@Override
		public void tratar(MensagemRecebida m) {
			String chave = m.numeroId() + "|" + m.jid();
			iniciadas.add(m);
			eventos.add("ini:" + m.waMsgId());
			int agora = dentro.merge(chave, 1, Integer::sum);
			maximo.merge(chave, agora, Math::max);
			try {
				acao.accept(m);
			}
			finally {
				dentro.merge(chave, -1, Integer::sum);
				eventos.add("fim:" + m.waMsgId());
			}
		}

		void zerar() {
			liberarTudo();
			iniciadas.clear();
			eventos.clear();
			dentro.clear();
			maximo.clear();
			retencoes.clear();
			acao = m -> {
			};
		}

		void liberarTudo() {
			retencoes.forEach(Retencao::liberar);
		}

		/** O que o tratador recebeu, na ordem em que as entregas começaram, sem a sentinela. */
		public List<MensagemRecebida> recebidas() {
			return iniciadas.stream().filter(m -> !SENTINELA.equals(m.jid())).toList();
		}

		public List<String> ids() {
			return recebidas().stream().map(MensagemRecebida::waMsgId).toList();
		}

		public List<String> eventos() {
			return List.copyOf(eventos);
		}

		/** O maior número de entregas ao mesmo tempo na mesma conversa (numeroId, jid). */
		public int maiorSimultaneidade(long numeroId, String jid) {
			return maximo.getOrDefault(numeroId + "|" + jid, 0);
		}

		public void aoTratar(Consumer<MensagemRecebida> novaAcao) {
			this.acao = novaAcao;
		}

		/** Segura (dentro do lock da conversa) toda mensagem que casa com o alvo, até {@link Retencao#liberar()}. */
		public Retencao segurar(Predicate<MensagemRecebida> alvo) {
			var r = new Retencao();
			retencoes.add(r);
			this.acao = m -> {
				if (alvo.test(m)) {
					r.entrou.countDown();
					try {
						if (!r.liberar.await(40, TimeUnit.SECONDS)) {
							throw new IllegalStateException("retenção nunca liberada (teste travado)");
						}
					}
					catch (InterruptedException erro) {
						Thread.currentThread().interrupt();
					}
				}
			};
			return r;
		}

		public Retencao segurarOPrimeiro() {
			var primeira = new java.util.concurrent.atomic.AtomicBoolean(true);
			return segurar(m -> primeira.compareAndSet(true, false));
		}
	}

	public static class Retencao {

		private final CountDownLatch entrou = new CountDownLatch(1);
		private final CountDownLatch liberar = new CountDownLatch(1);

		public boolean aguardarEntrada() {
			try {
				return entrou.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				return false;
			}
		}

		public void liberar() {
			liberar.countDown();
		}
	}

	/** A mensagem do webhook (messages.upsert) em construção. */
	public static class Msg {

		private final Map<String, Object> key = new LinkedHashMap<>();
		private final Map<String, Object> data = new LinkedHashMap<>();
		private final Map<String, Object> raiz = new LinkedHashMap<>();

		Msg(String jid, String id) {
			key.put("remoteJid", jid);
			key.put("fromMe", false);
			if (id != null) {
				key.put("id", id);
			}
			data.put("key", key);
			data.put("pushName", "Fulano");
			data.put("message", Map.of("conversation", "oi"));
			data.put("messageType", "conversation");
			raiz.put("event", "messages.upsert");
			raiz.put("data", data);
		}

		public Msg deMim() {
			key.put("fromMe", true);
			return this;
		}

		public Msg push(Object valor) {
			data.put("pushName", valor);
			return this;
		}

		public Msg semPush() {
			data.remove("pushName");
			return this;
		}

		public Msg participant(String jid) {
			key.put("participant", jid);
			return this;
		}

		public Msg chave(String campo, Object valor) {
			key.put(campo, valor);
			return this;
		}

		public Msg texto(String texto) {
			data.put("message", Map.of("conversation", texto));
			return this;
		}

		public String json() {
			return JSON.writeValueAsString(raiz);
		}
	}

	// --- ciclo de vida ---

	@BeforeEach
	void prepararDaConversa() {
		registro.zerar();
		jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(TEL1, idDoPrincipal).update();
	}

	@AfterEach
	void soltarTudo() {
		registro.liberarTudo();
		try {
			esperarAte(() -> locks.quantos() == 0, 5);
		}
		catch (UnsupportedOperationException semLock) {
			// vermelho esperado: o lock ainda é esqueleto
		}
		catch (AssertionError ficouPreso) {
			// o próprio teste já cobre o vazamento de vaga; aqui só não deixamos o banco do próximo teste em risco
		}
	}

	// --- helpers ---

	protected String proximoId() {
		return "WA" + (++sequencia) + "-" + Long.toHexString(System.nanoTime());
	}

	protected Msg msg(String jid, String id) {
		return new Msg(jid, id);
	}

	protected Msg msg(String jid) {
		return new Msg(jid, proximoId());
	}

	protected static String url(String instancia) {
		return "/webhook/evolution/" + instancia + "/" + TOKEN_DO_WEBHOOK.get(instancia);
	}

	/** POST no webhook da instância; autenticado, o Python sempre responde 200 {"ok": true}. */
	protected MvcResult postar(String instancia, Msg m) {
		var r = chamar(MockMvcRequestBuilders.post(url(instancia)).contentType(MediaType.APPLICATION_JSON)
				.content(m.json().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertThat(status(r)).as("webhook " + instancia + ": " + texto(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("{\"ok\":true}");
		return r;
	}

	protected MvcResult postar(Msg m) {
		return postar("teste", m);
	}

	protected static void esperarAte(BooleanSupplier condicao, int segundos) {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(segundos);
		while (System.nanoTime() < limite) {
			if (condicao.getAsBoolean()) {
				return;
			}
			dormir(10);
		}
		assertThat(condicao.getAsBoolean()).as("condição não atingida em " + segundos + " s").isTrue();
	}

	protected static void dormir(long ms) {
		try {
			Thread.sleep(ms);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(erro);
		}
	}

	/**
	 * Espera o processamento em segundo plano assentar, para conferir "nada aconteceu": manda uma mensagem sentinela
	 * (de uma conversa cadastrada) e espera por ela, mais uma folga curta para o que veio antes terminar.
	 */
	protected void aquietar() {
		if (jdbc.sql("SELECT count(*) FROM conversa WHERE numero_id = ? AND jid = ?").params(idDoPrincipal, SENTINELA)
				.query(Integer.class).single() == 0) {
			semearConversa(idDoPrincipal, SENTINELA);
		}
		String id = proximoId();
		postar(msg(SENTINELA, id));
		esperarAte(() -> registro.iniciadas.stream().anyMatch(m -> id.equals(m.waMsgId())), 10);
		dormir(300);
	}

	protected long semearGrupo(long numeroId, String jid) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (?, ?, 'grupo', '2026-10-01T00:00:00')")
				.params(numeroId, jid).update();
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
				.query(Long.class).single();
	}

	protected long numeroB() {
		return semearNumero("b", "B", 0, 1, "desconhecido", null, TEL2);
	}

	protected void registrarEnviada(long numeroId, String waMsgId) {
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) "
				+ "VALUES (?, ?, NULL, '2026-10-01T00:00:00')").params(numeroId, waMsgId).update();
	}

	protected int conversasDe(long numeroId, String jid) {
		return jdbc.sql("SELECT count(*) FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
				.query(Integer.class).single();
	}

	protected Map<String, Object> conversa(long numeroId, String jid) {
		return jdbc.sql("SELECT * FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query()
				.listOfRows().stream().findFirst().orElse(null);
	}

	protected int eventosRegistrados(long numeroId, String waMsgId) {
		return jdbc.sql("SELECT count(*) FROM webhook_evento WHERE numero_id = ? AND wa_msg_id = ?")
				.params(numeroId, waMsgId).query(Integer.class).single();
	}

	/** Posta as mensagens em sequência, esperando cada uma passar do dedupe (e uma folga) para chegarem ao lock em ordem. */
	protected void postarEmOrdem(String instancia, long numeroId, List<Msg> mensagens, List<String> ids) {
		for (int i = 0; i < mensagens.size(); i++) {
			postar(instancia, mensagens.get(i));
			String id = ids.get(i);
			esperarAte(() -> eventosRegistrados(numeroId, id) == 1, 10);
			dormir(40);
		}
	}

	protected List<String> ids(String prefixo, int n) {
		var l = new ArrayList<String>();
		for (int i = 0; i < n; i++) {
			l.add(prefixo + i);
		}
		return l;
	}
}
