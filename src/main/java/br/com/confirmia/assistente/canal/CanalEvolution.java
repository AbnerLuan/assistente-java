package br.com.confirmia.assistente.canal;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.numeros.banco.Lids;
import br.com.confirmia.assistente.webhook.Jids;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O EvolutionCanal do Python (canal.py:178-381): envia texto, mostra "digitando", baixa mídia e descobre os ids do bot pela
 * instância da Evolution do número. Toda operação confere antes se a instância é deste perfil. A apikey vai só no header; nem
 * ela nem o texto das mensagens vão para o log.
 */
final class CanalEvolution implements CanalDoNumero {

	private static final Logger log = LoggerFactory.getLogger(CanalEvolution.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final long DELAY_DIGITANDO_MS = 8000;

	private final Canais canais;
	private final long numeroId;
	private final String instancia;
	// O cache dos ids é a própria coluna: o telefone e o LID que o número tinha quando o canal foi criado
	private final String telefone;
	private volatile String botLid;

	CanalEvolution(Canais canais, NumeroDoCanal numero) {
		this.canais = canais;
		this.numeroId = numero.id();
		this.instancia = numero.instancia();
		this.telefone = numero.telefone();
		this.botLid = numero.botLid();
	}

	private record Resposta(int status, byte[] corpo) {
	}

	/** A Evolution respondeu fora de 2xx (o raise_for_status do httpx recusa também 3xx). */
	private static final class StatusRecusado extends RuntimeException {

		final int status;

		StatusRecusado(int status) {
			super("A Evolution respondeu " + status);
			this.status = status;
		}
	}

	private String urlDe(String caminho) {
		return canais.url + caminho + "/" + instancia;
	}

	private boolean deOutroPerfil(String acao) {
		if (canais.perfil.daInstancia(instancia)) {
			return false;
		}
		log.error("Instância {} é do outro perfil (o atendimento só opera atend-*): {} recusado, a Evolution não foi chamada",
				instancia, acao);
		return true;
	}

	private Resposta postar(CloseableHttpClient http, String url, String json, AtomicReference<HttpPost> atual)
			throws IOException {
		return postar(http, url, json, atual, Integer.MAX_VALUE - 8);
	}

	/** Com teto de bytes: lê no máximo teto + 1; quem chama confere se passou. */
	private Resposta postar(CloseableHttpClient http, String url, String json, AtomicReference<HttpPost> atual, int teto)
			throws IOException {
		var pedido = new HttpPost(url);
		pedido.addHeader("apikey", canais.chave);
		pedido.setEntity(new StringEntity(json, ContentType.APPLICATION_JSON));
		if (atual != null) {
			atual.set(pedido);
		}
		return http.execute(pedido, r -> {
			if (r.getEntity() == null) {
				return new Resposta(r.getCode(), new byte[0]);
			}
			try (var conteudo = r.getEntity().getContent()) {
				return new Resposta(r.getCode(), conteudo.readNBytes(teto == Integer.MAX_VALUE - 8 ? teto : teto + 1));
			}
		});
	}

	/** Como {@code postar}, deixando o pedido à vista de {@link Canais#abortarPedidoDe}: o envio em massa o aborta ao cancelar. */
	private Resposta postarRegistrado(CloseableHttpClient http, String url, String json) throws IOException {
		var atual = new AtomicReference<HttpPost>();
		canais.emCurso.put(Thread.currentThread(), atual);
		try {
			return postar(http, url, json, atual);
		}
		finally {
			canais.emCurso.remove(Thread.currentThread());
		}
	}

	private static void exigirSucesso(Resposta r) {
		if (r.status() < 200 || r.status() >= 300) {
			throw new StatusRecusado(r.status());
		}
	}

	private String agora() {
		return LocalDateTime.now(canais.relogio).format(SEGUNDOS);
	}

	// --- enviarTexto ---

	@Override
	public Envio enviarTexto(String jid, String texto, Long conversaId) {
		// Como o Python: a instância de outro perfil é recusada antes de qualquer outra conferência
		if (deOutroPerfil("enviar mensagem")) {
			return new Envio(false, null);
		}
		if (!canais.locks.seguradoPelaThreadAtual(numeroId, jid)) {
			throw new IllegalStateException("enviarTexto sem o lock da conversa (" + numeroId + ", " + jid
					+ "): o eco do envio poderia ser avaliado antes do registro");
		}
		return enviarTextoSemLock(jid, texto, conversaId);
	}

	@Override
	public Envio enviarTextoSemLock(String jid, String texto, Long conversaId) {
		if (deOutroPerfil("enviar mensagem")) {
			return new Envio(false, null);
		}
		Resposta r;
		try {
			var corpo = JSON.createObjectNode();
			corpo.put("number", jid);
			corpo.put("text", texto);
			r = postarRegistrado(canais.httpEnvio, urlDe("/message/sendText"), JSON.writeValueAsString(corpo));
			exigirSucesso(r);
		}
		catch (Exception erro) {
			if (Thread.currentThread().isInterrupted()) {
				throw new CancellationException("envio interrompido");
			}
			log.error("Falha ao enviar mensagem pela Evolution (instância {}) para {}", instancia, jid, erro);
			// A conexão nem abriu, ou a Evolution recusou o pedido (3xx e 4xx): a mensagem não saiu
			boolean recusado = erro instanceof StatusRecusado s && s.status < 500;
			boolean incerto = !(erro instanceof ConnectException || erro instanceof UnknownHostException)
					&& !(erro instanceof java.net.NoRouteToHostException) && !recusado;
			if (incerto) {
				canais.emDuvida.registrar(numeroId, jid, texto);
			}
			return new Envio(false, null, incerto, recusado);
		}
		String waMsgId = idDaResposta(r.corpo());
		if (waMsgId == null) {
			log.warn("A Evolution não devolveu o key.id do envio para {}: o eco será reconhecido pelo texto", jid);
			canais.emDuvida.registrar(numeroId, jid, texto);
			return new Envio(true, null);
		}
		try {
			canais.jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, ?, ?, ?) "
					+ "ON CONFLICT(numero_id, wa_msg_id) DO NOTHING")
				.param(numeroId).param(waMsgId).param(conversaId).param(agora()).update();
		}
		catch (Exception erro) {
			// A mensagem já saiu: o envio continua valendo, só o eco dela não será reconhecido
			log.error("Falha ao registrar o envio {} para {}", waMsgId, jid, erro);
		}
		return new Envio(true, waMsgId);
	}

	private static String idDaResposta(byte[] corpo) {
		try {
			JsonNode raiz = JSON.readTree(corpo);
			JsonNode chave = raiz == null ? null : raiz.get("key");
			JsonNode id = chave != null && chave.isObject() ? chave.get("id") : null;
			return id != null && id.isString() && !id.asString().isEmpty() ? id.asString() : null;
		}
		catch (RuntimeException naoEJson) {
			return null;
		}
	}

	// --- verificarWhatsapp ---

	@Override
	public Map<String, String> verificarWhatsapp(List<String> telefones) {
		if (deOutroPerfil("verificar telefones")) {
			throw new IllegalStateException("instância de outro perfil");
		}
		var pedido = JSON.createObjectNode();
		var numeros = pedido.putArray("numbers");
		telefones.forEach(numeros::add);
		JsonNode corpo;
		try {
			Resposta r = postarRegistrado(canais.httpInstancias, urlDe("/chat/whatsappNumbers"), JSON.writeValueAsString(pedido));
			exigirSucesso(r);
			corpo = JSON.readTree(r.corpo());
		}
		catch (IOException erro) {
			throw new IllegalStateException("falha ao verificar telefones: " + erro.getClass().getSimpleName(), erro);
		}
		if (corpo == null || !corpo.isArray()) {
			// 200 sem lista é resposta anômala, não "ninguém tem WhatsApp": quem chama tenta de novo
			throw new IllegalStateException("resposta inesperada ao verificar telefones");
		}
		var itens = new ArrayList<JsonNode>();
		corpo.forEach(i -> {
			if (i.isObject()) {
				itens.add(i);
			}
		});
		var achados = new LinkedHashMap<String, String>();
		for (JsonNode item : itens) {
			JsonNode jid = item.get("jid");
			JsonNode existe = item.get("exists");
			if (existe == null || !existe.isBoolean() || !existe.booleanValue() || jid == null || !jid.isString()
					|| Jids.telefoneDoJid(jid.asString()) == null) {
				continue;
			}
			String numero = digitos(item.get("number"));
			achados.put(numero.isEmpty() ? Jids.telefoneDoJid(jid.asString()) : numero, jid.asString());
		}
		var resultado = new LinkedHashMap<String, String>();
		for (String telefone : telefones) {
			resultado.put(telefone, achados.get(telefone));
		}
		// Um telefone e uma resposta só: o "number" pode vir sem o nono dígito, e o casamento é pela posição
		if (telefones.size() == 1 && itens.size() == 1 && resultado.get(telefones.getFirst()) == null && !achados.isEmpty()) {
			resultado.put(telefones.getFirst(), achados.values().iterator().next());
		}
		return resultado;
	}

	/** O {@code re.sub(r"[^0-9]", "", str(valor or ""))}: só dígitos ASCII. */
	private static String digitos(JsonNode no) {
		if (no == null || no.isNull()) {
			return "";
		}
		String texto = no.isString() ? no.asString() : no.isNumber() && no.decimalValue().signum() != 0 ? no.asString() : "";
		var saida = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c >= '0' && c <= '9') {
				saida.append(c);
			}
		}
		return saida.toString();
	}

	// --- digitando ---

	private final class LacoDigitando implements Digitando {

		private final String jid;
		private final AtomicReference<HttpPost> atual = new AtomicReference<>();
		private volatile boolean fechado;
		private final Thread thread;
		/** O primeiro pedido saiu (ou está saindo): fechar logo depois dá a ele um instante para chegar, em vez de abortá-lo no ar. */
		private final java.util.concurrent.CountDownLatch primeiro = new java.util.concurrent.CountDownLatch(1);
		private volatile long primeiroEm;

		LacoDigitando(String jid) {
			this.jid = jid;
			this.thread = Thread.ofVirtual().name("digitando-", 0).start(this::laco);
		}

		private void laco() {
			var corpo = JSON.createObjectNode();
			corpo.put("number", jid);
			corpo.put("presence", "composing");
			corpo.put("delay", DELAY_DIGITANDO_MS);
			String json = JSON.writeValueAsString(corpo);
			while (!fechado) {
				long inicio = canais.monotonico.nanos();
				if (primeiro.getCount() > 0) {
					primeiroEm = canais.monotonico.nanos();
					primeiro.countDown();
				}
				try {
					exigirSucesso(postar(canais.httpPresenca, urlDe("/chat/sendPresence"), json, atual));
				}
				catch (Exception erro) {
					if (fechado) {
						return;
					}
					log.debug("Falha ao mandar 'digitando' para {}: {}", jid, erro.getClass().getSimpleName());
				}
				// Se voltou antes do delay (erro, Evolution que não segura), espera o resto: sem isso o laço martelaria
				long restoMs = DELAY_DIGITANDO_MS - (canais.monotonico.nanos() - inicio) / 1_000_000;
				if (restoMs > 0) {
					try {
						Thread.sleep(restoMs);
					}
					catch (InterruptedException interrompido) {
						return;
					}
				}
			}
		}

		@Override
		public void close() {
			// Um bloco curto (a espera do "digitando" voltou na hora) não aborta o primeiro pedido antes de ele sair: espera-o começar
			// e lhe dá até 100 ms de chegada. Num bloco de segundos (o real) o pedido já saiu há muito e não há espera nenhuma
			try {
				if (primeiro.await(1, java.util.concurrent.TimeUnit.SECONDS)) {
					long resta = 100_000_000L - (canais.monotonico.nanos() - primeiroEm);
					if (resta > 0) {
						Thread.sleep(resta / 1_000_000, (int) (resta % 1_000_000));
					}
				}
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
			fechado = true;
			thread.interrupt();
			var pedido = atual.get();
			if (pedido != null) {
				pedido.abort();
			}
			try {
				thread.join();
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
	}

	@Override
	public Digitando digitando(String jid) {
		if (deOutroPerfil("mostrar 'digitando'")) {
			return () -> {
			};
		}
		return new LacoDigitando(jid);
	}

	// --- baixarMidia ---

	private static final int LIMITE_DA_MIDIA_BYTES = 5 * 1024 * 1024;
	/** O base64 de 5 MiB + 1 byte, mais 4 KiB do JSON em volta: a resposta de mídia nunca passa disto sem a mídia passar de 5 MiB. */
	private static final int TETO_DA_RESPOSTA_DE_MIDIA = (LIMITE_DA_MIDIA_BYTES + 3) / 3 * 4 + 4096;

	@Override
	public byte[] baixarMidia(JsonNode key) {
		if (deOutroPerfil("baixar mídia")) {
			return new byte[0];
		}
		ObjectNode corpo = JSON.createObjectNode();
		corpo.putObject("message").set("key", key);
		corpo.put("convertToMp4", false);
		try {
			Resposta r = postar(canais.httpMidia, urlDe("/chat/getBase64FromMediaMessage"), JSON.writeValueAsString(corpo),
					null, TETO_DA_RESPOSTA_DE_MIDIA);
			exigirSucesso(r);
			if (r.corpo().length > TETO_DA_RESPOSTA_DE_MIDIA) {
				// Mais que o base64 de 5 MiB (mais o JSON em volta): a mídia passa do limite de imagem; devolve um byte a mais
				// que ele, que é o que o chamador confere ("Imagem grande demais"), sem guardar a resposta inteira na memória
				return new byte[LIMITE_DA_MIDIA_BYTES + 1];
			}
			JsonNode raiz = JSON.readTree(r.corpo());
			JsonNode base64 = raiz != null && raiz.isObject() ? raiz.get("base64") : null;
			if (base64 == null || !base64.isString()) {
				throw new IllegalStateException("a Evolution não devolveu o base64 da mídia");
			}
			return b64decode(base64.asString());
		}
		catch (IOException erro) {
			throw new IllegalStateException("falha ao baixar a mídia: " + erro.getClass().getSimpleName(), erro);
		}
	}

	/** O {@code base64.b64decode} do Python (sem validate): ignora o que está fora do alfabeto; preenchimento errado é erro. */
	static byte[] b64decode(String texto) {
		var saida = new java.io.ByteArrayOutputStream();
		int quad = 0;
		int pads = 0;
		int esquerda = 0;
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c > 127) {
				throw new IllegalArgumentException("a string deve ter só ASCII");
			}
			if (c == '=') {
				if (quad >= 2 && quad + ++pads >= 4) {
					quad = 0;
					break;
				}
				continue;
			}
			int v = c >= 'A' && c <= 'Z' ? c - 'A' : c >= 'a' && c <= 'z' ? c - 'a' + 26
					: c >= '0' && c <= '9' ? c - '0' + 52 : c == '+' ? 62 : c == '/' ? 63 : -1;
			if (v < 0) {
				continue;
			}
			pads = 0;
			switch (quad) {
				case 0 -> {
					esquerda = v;
					quad = 1;
				}
				case 1 -> {
					saida.write((esquerda << 2) | (v >> 4));
					esquerda = v & 0xf;
					quad = 2;
				}
				case 2 -> {
					saida.write((esquerda << 4) | (v >> 2));
					esquerda = v & 0x3;
					quad = 3;
				}
				default -> {
					saida.write((esquerda << 6) | v);
					quad = 0;
				}
			}
		}
		if (quad != 0) {
			throw new IllegalArgumentException("preenchimento incorreto do base64");
		}
		return saida.toByteArray();
	}

	// --- idsDoBot ---

	private String telefoneNaEvolution() {
		if (deOutroPerfil("descobrir o número do bot")) {
			return null;
		}
		String dono;
		String telefoneDoDono;
		try {
			var pedido = new HttpGet(canais.url + "/instance/fetchInstances?instanceName="
					+ URLEncoder.encode(instancia, StandardCharsets.UTF_8));
			pedido.addHeader("apikey", canais.chave);
			Resposta r = canais.httpInstancias.execute(pedido, resp -> new Resposta(resp.getCode(),
					resp.getEntity() == null ? new byte[0] : EntityUtils.toByteArray(resp.getEntity())));
			exigirSucesso(r);
			JsonNode instancias = JSON.readTree(r.corpo());
			JsonNode primeira = instancias != null && instancias.isArray() && instancias.size() > 0 ? instancias.get(0) : null;
			JsonNode ownerJid = primeira != null && primeira.isObject() ? primeira.get("ownerJid") : null;
			dono = ownerJid != null && ownerJid.isString() ? ownerJid.asString() : null;
			telefoneDoDono = Jids.telefoneDoJid(dono);
		}
		catch (Exception erro) {
			log.error("Falha ao descobrir o número do bot na Evolution (instância {})", instancia, erro);
			return null;
		}
		String lid = Jids.lidDoJid(dono);
		if (lid != null && !lid.equals(Lids.normalizarLid(botLid))) {
			// Instância cujo ownerJid já vem como LID: é com ele que este número aparece para os outros
			try {
				canais.jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").param(lid).param(numeroId).update();
				botLid = lid;
			}
			catch (Exception erro) {
				log.error("Falha ao gravar o LID do número {}", instancia, erro);
			}
		}
		if (telefoneDoDono == null) {
			log.warn("A Evolution não informou o telefone no ownerJid da instância {}", instancia);
		}
		return telefoneDoDono;
	}

	@Override
	public Set<String> idsDoBot() {
		if (deOutroPerfil("buscar os ids do bot")) {
			return new HashSet<>();
		}
		var ids = new HashSet<String>();
		String tel = telefone == null || telefone.isEmpty() ? null : telefone;
		if (tel == null) {
			tel = telefoneNaEvolution();
			if (tel != null) {
				try {
					canais.jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").param(tel).param(numeroId).update();
				}
				catch (Exception erro) {
					log.error("Falha ao gravar o telefone do número {}", instancia, erro);
				}
			}
		}
		if (tel != null) {
			ids.add(tel + "@s.whatsapp.net");
		}
		String lid = Lids.normalizarLid(botLid);
		if (lid != null) {
			ids.add(lid);
		}
		return ids;
	}
}
