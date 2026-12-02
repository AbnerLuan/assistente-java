package br.com.confirmia.assistente.canal;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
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

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.numeros.banco.Lids;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.base.whatsapp.Telefones;
import br.com.confirmia.assistente.canal.PedidosDaEvolution.Resposta;
import br.com.confirmia.assistente.canal.PedidosDaEvolution.StatusRecusado;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O canal pela Evolution: envia texto, mostra "digitando", baixa mídia, verifica telefones e descobre os ids do bot pela
 * instância da Evolution do número. Toda operação confere antes se a instância é deste perfil. A apikey vai só no header (ver
 * {@link PedidosDaEvolution}); nem ela nem o texto das mensagens vão para o log.
 */
final class CanalEvolution implements CanalDoNumero {

	private static final Logger log = LoggerFactory.getLogger(CanalEvolution.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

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

	private String agora() {
		return LocalDateTime.now(canais.relogio).format(SEGUNDOS);
	}

	@Override
	public Envio enviarTexto(String jid, String texto, Long conversaId) {
		// A instância de outro perfil é recusada antes de qualquer outra conferência
		if (deOutroPerfil("enviar mensagem")) {
			return new Envio(false, null);
		}
		if (!canais.locks.seguradoPelaThreadAtual(numeroId, jid)) {
			throw new IllegalStateException("enviarTexto sem o lock da conversa (" + numeroId + ", " + jid
					+ "): o eco do envio poderia ser avaliado antes do registro");
		}
		return enviar(jid, texto, conversaId);
	}

	@Override
	public Envio enviarTexto(String jid, String texto, Long conversaId, @Nullable Citacao citando) {
		if (deOutroPerfil("enviar mensagem")) {
			return new Envio(false, null);
		}
		if (!canais.locks.seguradoPelaThreadAtual(numeroId, jid)) {
			throw new IllegalStateException("enviarTexto sem o lock da conversa (" + numeroId + ", " + jid
					+ "): o eco do envio poderia ser avaliado antes do registro");
		}
		return enviar(jid, texto, conversaId, citando);
	}

	@Override
	public Envio enviarTextoSemLock(String jid, String texto, Long conversaId) {
		if (deOutroPerfil("enviar mensagem")) {
			return new Envio(false, null);
		}
		return enviar(jid, texto, conversaId);
	}

	/** O envio em si, depois das conferências de perfil e de lock. */
	private Envio enviar(String jid, String texto, Long conversaId) {
		return enviar(jid, texto, conversaId, null);
	}

	private Envio enviar(String jid, String texto, Long conversaId, @Nullable Citacao citando) {
		Resposta r;
		try {
			var corpo = JSON.createObjectNode();
			corpo.put("number", jid);
			corpo.put("text", texto);
			if (citando != null) {
				var citada = corpo.putObject("quoted");
				var chave = citada.putObject("key");
				chave.put("id", citando.waMsgId());
				chave.put("remoteJid", jid);
				chave.put("fromMe", false);
				if (citando.participante() != null) {
					chave.put("participant", citando.participante());
				}
				if (citando.texto() != null) {
					citada.putObject("message").put("conversation", citando.texto());
				}
			}
			r = canais.pedidos.postarRegistrado(canais.httpEnvio, urlDe("/message/sendText"), JSON.writeValueAsString(corpo));
			PedidosDaEvolution.exigirSucesso(r);
		}
		catch (Exception erro) {
			if (Thread.currentThread().isInterrupted()) {
				throw new CancellationException("envio interrompido");
			}
			log.error("Falha ao enviar mensagem pela Evolution (instância {}) para {}", instancia, mascarado(jid), erro);
			// A conexão nem abriu, ou a Evolution recusou o pedido (3xx e 4xx): a mensagem não saiu
			boolean recusado = erro instanceof StatusRecusado s && s.status < 500;
			boolean incerto = !(erro instanceof ConnectException || erro instanceof UnknownHostException)
					&& !(erro instanceof NoRouteToHostException) && !recusado;
			if (incerto) {
				canais.emDuvida.registrar(numeroId, jid, texto);
			}
			return new Envio(false, null, incerto, recusado);
		}
		String waMsgId = idDaResposta(r.corpo());
		if (waMsgId == null) {
			log.warn("A Evolution não devolveu o key.id do envio para {}: o eco será reconhecido pelo texto", mascarado(jid));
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
			log.error("Falha ao registrar o envio {} para {}", waMsgId, mascarado(jid), erro);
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
			Resposta r = canais.pedidos.postarRegistrado(canais.httpInstancias, urlDe("/chat/whatsappNumbers"), JSON.writeValueAsString(pedido));
			PedidosDaEvolution.exigirSucesso(r);
			corpo = JSON.readTree(r.corpo());
		}
		catch (StatusRecusado recusado) {
			// 400 e 422: o telefone é que está malformado; 401, 403, 404, 429 e 5xx seguem como falha da Evolution
			if (recusado.status == 400 || recusado.status == 422) {
				throw new TelefoneRecusado(recusado.status);
			}
			throw recusado;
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

	/** Os dígitos do {@code number} da Evolution: texto, ou número diferente de zero; o resto vira vazio. */
	private static String digitos(JsonNode no) {
		if (no == null || no.isNull()) {
			return "";
		}
		String texto = no.isString() ? no.asString() : no.isNumber() && no.decimalValue().signum() != 0 ? no.asString() : "";
		return Telefones.soDigitos(texto);
	}

	@Override
	public Digitando digitando(String jid) {
		if (deOutroPerfil("mostrar 'digitando'")) {
			return () -> {
			};
		}
		return new DigitandoEmLaco(jid, urlDe("/chat/sendPresence"), canais.httpPresenca, canais.pedidos, canais.monotonico);
	}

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
			Resposta r = canais.pedidos.postarComTeto(canais.httpMidia, urlDe("/chat/getBase64FromMediaMessage"),
					JSON.writeValueAsString(corpo), TETO_DA_RESPOSTA_DE_MIDIA);
			PedidosDaEvolution.exigirSucesso(r);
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
			return Base64Tolerante.decodificar(base64.asString());
		}
		catch (IOException erro) {
			throw new IllegalStateException("falha ao baixar a mídia: " + erro.getClass().getSimpleName(), erro);
		}
	}

	private String telefoneNaEvolution() {
		if (deOutroPerfil("descobrir o número do bot")) {
			return null;
		}
		String dono;
		String telefoneDoDono;
		try {
			Resposta r = canais.pedidos.obter(canais.httpInstancias,
					canais.url + "/instance/fetchInstances?instanceName=" + URLEncoder.encode(instancia, StandardCharsets.UTF_8));
			PedidosDaEvolution.exigirSucesso(r);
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

	/** O jid para o log sem o telefone inteiro: só o sufixo e os 4 últimos dígitos do número. */
	static String mascarado(String jid) {
		int arroba = jid.indexOf('@');
		String numero = arroba < 0 ? jid : jid.substring(0, arroba);
		String resto = arroba < 0 ? "" : jid.substring(arroba);
		return "***" + (numero.length() <= 4 ? numero : numero.substring(numero.length() - 4)) + resto;
	}
}
