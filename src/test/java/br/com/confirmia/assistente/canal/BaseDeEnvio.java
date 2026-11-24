package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.whatsapp.CanalDoNumero;
import br.com.confirmia.assistente.base.whatsapp.Envio;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 08 (envio no WhatsApp). TRAVA ABSOLUTA (D16, CA08.1): a Evolution é sempre a
 * {@link EvolutionFalsa} no loopback, que registra cada sendText; nada sai de verdade. HTTP por MockMvc, banco por SQL,
 * relógio de calendário e monotônico de teste, o log do pacote capturado em DEBUG ({@link #log}).
 *
 * <p>
 * Numeros sintéticos: "teste" (principal, TEL1), "beta" (TEL2) e "atend-teste" no ATENDIMENTO. JIDs 55000000000NN, grupos
 * 120363000000000NN@g.us, LIDs 1000000000000NN@lid.
 */
public abstract class BaseDeEnvio extends TesteBase {

	public static final String SEGREDO_DO_WEBHOOK = "segredo-webhook-sintetico-dos-testes-0123456789";
	public static final String TEL1 = "5500000000001";
	public static final String TEL2 = "5500000000002";
	public static final String JID1 = TEL1 + "@s.whatsapp.net";
	public static final String JID2 = TEL2 + "@s.whatsapp.net";
	public static final String CLIENTE = "5500000000010@s.whatsapp.net";
	public static final String TERCEIRO = "5500000000011@s.whatsapp.net";
	public static final String HUMANO = "5500000000012@s.whatsapp.net";
	public static final String MEMBRO = "5500000000013@s.whatsapp.net";
	public static final String ADMIN = "5500000000014@s.whatsapp.net";
	public static final String SENTINELA = "5500000000099@s.whatsapp.net";
	public static final String GRUPO = "120363000000000001@g.us";
	public static final String GRUPO2 = "120363000000000002@g.us";
	public static final String LID1 = "100000000000001@lid";
	public static final String LID2 = "100000000000002@lid";

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	@Autowired
	protected Environment env;
	@Autowired
	protected LocksDeConversa locks;
	@Autowired
	protected TravasDeEnvio travas;
	@Autowired
	protected EstadoDasConexoes estadoDasConexoes;
	@Autowired
	protected Canais canais;
	@Autowired
	protected EnviosEmDuvida emDuvida;
	protected final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	protected LogDeTeste log;
	protected long idPrincipal;
	private long agenteId;
	private final java.util.concurrent.atomic.AtomicInteger sequencia = new java.util.concurrent.atomic.AtomicInteger();

	@BeforeEach
	void prepararEnvio() {
		assertThat(evo.url()).as("TRAVA ABSOLUTA: a Evolution dos testes é só o loopback").startsWith("http://127.0.0.1:");
		assertThat(java.net.URI.create(env.getProperty("assistente.evolution-url")).getHost())
				.as("TRAVA ABSOLUTA: assistente.evolution-url é só o loopback").isIn("127.0.0.1", "localhost");
		evo.zerar();
		estadoDasConexoes.reiniciarTudo();
		// Envios em dúvida são memória do processo: o que sobrou de outro teste vence (601 s no monotônico, sem mexer no calendário)
		relogio.monotonico().avancar(Duration.ofSeconds(601));
		agenteId = 0;
		idPrincipal = semearNumero(principal(), "Principal", 1, 1, "conectado", TEL1, null);
		evo.instancia(principal(), "open", JID1);
		log = new LogDeTeste();
	}

	@AfterEach
	void encerrarEnvio() {
		log.close();
		// o que sobrou em segundo plano precisa acabar antes de o próximo teste recriar o banco
		try {
			esperarAte(() -> locks.quantos() == 0 && travas.quantas() == 0, 15);
		}
		catch (AssertionError ficouPreso) {
			// o próprio teste cobre o vazamento
		}
		assertThat(evo.semChave()).as("pedidos sem a apikey certa").isEmpty();
		assertThat(evo.estranhas()).as("pedidos fora do recorte da Evolution falsa (ex.: sendMedia)").isEmpty();
		// CA08.29: nenhum envio sai por instância do outro perfil
		for (var p : evo.pedidos()) {
			if (p.caminho().startsWith("/message/") || p.caminho().startsWith("/chat/")) {
				String instancia = p.caminho().substring(p.caminho().lastIndexOf('/') + 1);
				assertThat(instancia.startsWith("atend-")).as("instância do outro perfil chamada: " + p.caminho())
						.isEqualTo(atendimento());
			}
		}
	}

	// --- perfil ---

	protected boolean atendimento() {
		return "ATENDIMENTO".equals(env.getProperty("assistente.perfil"));
	}

	/** O nome da instância no perfil do contexto: "beta" no PESSOAL, "atend-beta" no ATENDIMENTO. */
	protected String inst(String nome) {
		return atendimento() ? "atend-" + nome : nome;
	}

	protected String principal() {
		return inst("teste");
	}

	// --- canal ---

	/** O canal do número, como o produz Canais.doNumero (a única forma de obter um canal), a partir da linha do banco. */
	protected CanalDoNumero canal(long numeroId) {
		var n = jdbc.sql("SELECT instancia, telefone, bot_lid, ativo, status FROM numero WHERE id = ?").param(numeroId)
				.query((rs, i) -> new NumeroDoCanal(numeroId, rs.getString("instancia"), rs.getString("telefone"),
						rs.getString("bot_lid"), rs.getInt("ativo") != 0, rs.getString("status")))
				.single();
		return canais.doNumero(n);
	}

	/** O "key" de uma mensagem do webhook, para baixarMidia. */
	protected static JsonNode chaveDaMensagem(String id) {
		return JSON.valueToTree(Map.of("remoteJid", CLIENTE, "fromMe", false, "id", id));
	}

	/** enviarTexto com o lock da conversa seguro, como todo envio da spec 08 (D5). */
	protected Envio enviar(CanalDoNumero canal, long numeroId, String jid, String texto, Long conversaId) {
		return locks.comLock(numeroId, jid, () -> canal.enviarTexto(jid, texto, conversaId));
	}

	/**
	 * Como a resposta, o aviso e o lembrete saem (D5, D9): lock da conversa e só depois a trava de envio do destino, o canal
	 * do número por dentro.
	 */
	protected Envio enviarComTrava(CanalDoNumero canal, long numeroId, String jid, String texto, Long conversaId) {
		return locks.comLock(numeroId, jid,
				() -> travas.comTrava(jid, numeroId, texto, () -> canal.enviarTexto(jid, texto, conversaId)));
	}

	// --- tempo ---

	protected String agoraMais(long segundos) {
		return LocalDateTime.ofInstant(relogio.instant(), RelogioDeTeste.ZONA).plusSeconds(segundos).format(SEGUNDOS);
	}

	protected String hoje() {
		return agoraMais(0).substring(0, 10);
	}

	protected void avancar(long segundos) {
		relogio.avancar(Duration.ofSeconds(segundos));
	}

	// --- dados ---

	protected long semearNumero(String instancia, String apelido, int principal, int ativo, String status, String telefone,
			String botLid) {
		jdbc.sql("INSERT INTO numero (instancia, apelido, principal, ativo, status, telefone, bot_lid, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, '2026-10-01T00:00:00')")
				.params(instancia, apelido, principal, ativo, status, telefone, botLid).update();
		return jdbc.sql("SELECT id FROM numero WHERE instancia = ?").param(instancia).query(Long.class).single();
	}

	/** O número "beta" (TEL2), ativo e conectado, e a instância na Evolution falsa. */
	protected long numeroBeta() {
		evo.instancia(inst("beta"), "open", JID2);
		return semearNumero(inst("beta"), "Beta", 0, 1, "conectado", TEL2, null);
	}

	protected long agenteAtivo() {
		if (agenteId == 0) {
			agenteId = semearAgente(1);
		}
		return agenteId;
	}

	protected long semearAgente(int ativo) {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ativo, criado_em, atualizado_em) "
				+ "VALUES (?, 'prompt sintetico', 'modelo-falso', ?, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
				.params("agente-" + System.nanoTime(), ativo).update();
		return jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
	}

	protected long semearServico(int ativo) {
		jdbc.sql("INSERT INTO servico (nome, webhook_url, ativo, criado_em) "
				+ "VALUES (?, 'https://servico.example.com/hook', ?, '2026-10-01T00:00:00')")
				.params("servico-" + System.nanoTime(), ativo).update();
		return jdbc.sql("SELECT max(id) FROM servico").query(Long.class).single();
	}

	/** Linha de conversa crua. destinoTipo null = sem destino (destino_id e módulo nulos, como o CHECK exige). */
	protected long conversa(long numeroId, String jid, String tipo, int autorizada, String destinoTipo, Long destinoId,
			int responderSempre, Double limite) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, responder_sempre, "
				+ "limite_diario_usd, criada_em) VALUES (?, ?, ?, ?, ?, ?, ?, ?, '2026-10-01T00:00:00')")
				.params(numeroId, jid, tipo, destinoTipo, destinoId, autorizada, responderSempre, limite).update();
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query(Long.class)
				.single();
	}

	/** Individual autorizada no principal, com o agente ativo. */
	protected long autorizada(String jid) {
		return conversa(idPrincipal, jid, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
	}

	protected long autorizadaEm(long numeroId, String jid) {
		return conversa(numeroId, jid, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
	}

	protected long grupo(String jid, boolean responderSempre) {
		return conversa(idPrincipal, jid, "grupo", 1, "AGENTE", agenteAtivo(), responderSempre ? 1 : 0, null);
	}

	protected long semearFato(long conversaId, String texto) {
		jdbc.sql("INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, 'manual', '2026-10-01T00:00:00')")
				.params(conversaId, conversaId, texto).update();
		return jdbc.sql("SELECT max(id) FROM fato").query(Long.class).single();
	}

	protected List<String> fatos(long conversaId) {
		return jdbc.sql("SELECT texto FROM fato WHERE conversa_id = ? ORDER BY id").param(conversaId).query(String.class).list();
	}

	protected long semearLembrete(long conversaId, String texto, String dispararEm) {
		jdbc.sql("INSERT INTO lembrete (conversa_id, jid, texto, disparar_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?)")
				.params(conversaId, conversaId, texto, dispararEm).update();
		return jdbc.sql("SELECT max(id) FROM lembrete").query(Long.class).single();
	}

	protected Map<String, Object> conversaDe(long id) {
		return jdbc.sql("SELECT * FROM conversa WHERE id = ?").param(id).query().listOfRows().stream().findFirst().orElse(null);
	}

	protected int contar(String tabela, String onde, Object... params) {
		return jdbc.sql("SELECT count(*) FROM " + tabela + (onde.isEmpty() ? "" : " WHERE " + onde)).params(params)
				.query(Integer.class).single();
	}

	protected List<String> enviadasRegistradas(long numeroId) {
		// Sem os envios da conversa sentinela do aquietar() (como o envios() também os tira)
		return jdbc.sql("SELECT wa_msg_id FROM mensagem_enviada WHERE numero_id = ? AND (conversa_id IS NULL OR conversa_id NOT IN "
				+ "(SELECT id FROM conversa WHERE jid = ?)) ORDER BY wa_msg_id").param(numeroId).param(SENTINELA)
				.query(String.class).list();
	}

	protected int eventosRegistrados(long numeroId, String waMsgId) {
		return contar("webhook_evento", "numero_id = ? AND wa_msg_id = ?", numeroId, waMsgId);
	}

	protected void inserirUso(long conversaId, String jid, double custo, String criadoEm) {
		jdbc.sql("INSERT INTO uso (conversa_id, jid, modelo, tipo, custo_usd, criado_em) "
				+ "VALUES (?, ?, 'modelo-falso', 'resposta', ?, ?)").params(conversaId, jid, custo, criadoEm).update();
	}

	// --- o que a Evolution falsa recebeu ---

	/** Um sendText que chegou à Evolution falsa. */
	public record Enviado(String instancia, String number, String text) {
	}

	/** Todos os sendText, sem os da sentinela da {@link #aquietar()}. */
	protected List<Enviado> envios() {
		return todosOsEnvios().stream().filter(e -> !SENTINELA.equals(e.number())).toList();
	}

	protected List<Enviado> todosOsEnvios() {
		var lista = new ArrayList<Enviado>();
		for (var p : evo.chamadas("sendtext")) {
			JsonNode j = p.json();
			lista.add(new Enviado(p.caminho().substring(p.caminho().lastIndexOf('/') + 1), j.path("number").asString(),
					j.path("text").asString()));
		}
		return lista;
	}

	protected List<String> textosEnviados() {
		return envios().stream().map(Enviado::text).toList();
	}

	// --- webhook ---

	/** A mensagem do webhook (messages.upsert) em construção. */
	public static final class Msg {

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
			data.put("messageTimestamp", 1_700_000_000);
			raiz.put("event", "messages.upsert");
			raiz.put("data", data);
		}

		public Msg deMim() {
			key.put("fromMe", true);
			return this;
		}

		public Msg participant(String jid) {
			key.put("participant", jid);
			return this;
		}

		public Msg participantAlt(Object jid) {
			key.put("participantAlt", jid);
			return this;
		}

		public Msg remoteJidAlt(String jid) {
			key.put("remoteJidAlt", jid);
			return this;
		}

		public Msg chave(String campo, Object valor) {
			key.put(campo, valor);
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

		public Msg timestamp(Object valor) {
			data.put("messageTimestamp", valor);
			return this;
		}

		public Msg texto(String texto) {
			data.put("message", Map.of("conversation", texto));
			data.put("messageType", "conversation");
			return this;
		}

		public Msg estendida(String texto) {
			data.put("message", Map.of("extendedTextMessage", Map.of("text", texto)));
			data.put("messageType", "extendedTextMessage");
			return this;
		}

		/** extendedTextMessage com o contextInfo dado (qualquer valor, inclusive malformado). */
		public Msg comContexto(String texto, Object contextInfo) {
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("text", texto);
			corpo.put("contextInfo", contextInfo);
			data.put("message", Map.of("extendedTextMessage", corpo));
			data.put("messageType", "extendedTextMessage");
			return this;
		}

		public Msg mencionando(String texto, String... jids) {
			return comContexto(texto, Map.of("mentionedJid", List.of(jids)));
		}

		public Msg respondendoA(String texto, String autorDaCitada) {
			return comContexto(texto, Map.of("participant", autorDaCitada, "stanzaId", "abc"));
		}

		public Msg imagem(Object legenda, Object mimetype) {
			var corpo = new LinkedHashMap<String, Object>();
			if (mimetype != null) {
				corpo.put("mimetype", mimetype);
			}
			if (legenda != null) {
				corpo.put("caption", legenda);
			}
			data.put("message", Map.of("imageMessage", corpo));
			data.put("messageType", "imageMessage");
			return this;
		}

		public Msg audio(Object segundos) {
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("seconds", segundos);
			data.put("message", Map.of("audioMessage", corpo));
			data.put("messageType", "audioMessage");
			return this;
		}

		/** audioMessage sem "seconds" nenhum. */
		public Msg audioSemDuracao() {
			data.put("message", Map.of("audioMessage", Map.of()));
			data.put("messageType", "audioMessage");
			return this;
		}

		public Msg cru(Object message, Object messageType) {
			data.put("message", message);
			data.put("messageType", messageType);
			return this;
		}

		public Msg semMessage() {
			data.remove("message");
			return this;
		}

		public String json() {
			String json = JSON.writeValueAsString(raiz);
			// valores crus: a string marcadora vira o número cru (NaN, Infinity, 1000000000000000000000000000000...)
			return java.util.regex.Pattern.compile("\"@@RAW:([^\"]*)@@\"").matcher(json).replaceAll(m -> m.group(1));
		}

		/** Marcador de número cru para audio(...) e timestamp(...): NaN, Infinity, -Infinity, 1e30... */
		public static String cru(String numero) {
			return "@@RAW:" + numero + "@@";
		}

		/** Campo solto em "data" (ex.: contextInfo no nível de data, o fallback de roteamento.py:287). */
		public Msg dado(String campo, Object valor) {
			data.put(campo, valor);
			return this;
		}

		public String id() {
			return String.valueOf(key.get("id"));
		}
	}

	/** JID sintético 55000000000NN@s.whatsapp.net (NN de 00 a 99). */
	protected static String jidN(int n) {
		return "55000000000" + String.format("%02d", n) + "@s.whatsapp.net";
	}

	protected String proximoId() {
		return "WA" + sequencia.incrementAndGet() + "-" + Long.toHexString(System.nanoTime());
	}

	protected Msg msg(String jid, String id) {
		return new Msg(jid, id);
	}

	protected Msg msg(String jid) {
		return new Msg(jid, proximoId());
	}

	protected static String tokenDoWebhook(String instancia) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(SEGREDO_DO_WEBHOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(instancia.getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected static String urlDoWebhook(String instancia) {
		return "/webhook/evolution/" + instancia + "/" + tokenDoWebhook(instancia);
	}

	protected MvcResult postarJson(String instancia, String json) {
		return chamar(MockMvcRequestBuilders.post(urlDoWebhook(instancia)).contentType(MediaType.APPLICATION_JSON)
				.content(json.getBytes(StandardCharsets.UTF_8)));
	}

	/** POST no webhook da instância; autenticado, sempre 200 {"ok": true} (garantia 4). */
	protected MvcResult postar(String instancia, Msg m) {
		var r = postarJson(instancia, m.json());
		assertThat(status(r)).as("webhook " + instancia + ": " + texto(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("{\"ok\":true}");
		return r;
	}

	protected MvcResult postar(Msg m) {
		return postar(principal(), m);
	}

	// --- espera ---

	protected void esperarEnvios(int n) {
		esperarAte(() -> envios().size() >= n, 10);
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
	 * Espera o processamento em segundo plano assentar, para conferir "nada aconteceu": uma mensagem sentinela (ANOTAR numa
	 * conversa à parte, que grava o fato antes de qualquer envio) e uma folga curta. Quem chama não pode estar segurando lock.
	 */
	protected void aquietar() {
		Long conversa = jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(idPrincipal, SENTINELA)
				.query(Long.class).optional().orElse(null);
		if (conversa == null) {
			conversa = autorizada(SENTINELA);
		}
		long id = conversa;
		int antes = fatos(id).size();
		postar(msg(SENTINELA).texto("ANOTAR sentinela"));
		esperarAte(() -> fatos(id).size() > antes, 15);
		dormir(300);
		esperarAte(() -> locks.quantos() == 0, 15);
	}
}
