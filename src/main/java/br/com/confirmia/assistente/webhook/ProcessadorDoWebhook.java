package br.com.confirmia.assistente.webhook;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.LocksDeConversa;
import br.com.confirmia.assistente.numeros.evolution.SessoesEncerradas;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.nucleo.Perfil;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O {@code processar} de roteamento.py:335-424, em segundo plano depois da resposta (spec 03). Para no ponto em que a
 * mensagem seria tratada: o {@link TratadorDeMensagem} (PESSOAL) e o {@link ProcessadorDoAtendimento} (ATENDIMENTO).
 * Nenhuma exceção sai daqui.
 */
@Component
class ProcessadorDoWebhook {

	private static final Logger log = LoggerFactory.getLogger(ProcessadorDoWebhook.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Map<String, String> STATUS_DA_EVOLUTION = Map.of("open", "conectado", "connecting",
			"conectando", "close", "desconectado");

	private final BancoDoWebhook banco;
	private final RepositorioDeNumeros numeros;
	private final SessoesEncerradas sessoes;
	private final LocksDeConversa locks;
	private final Perfil perfil;
	private final TratadorDeMensagem tratador;
	private final ProcessadorDoAtendimento atendimento;

	ProcessadorDoWebhook(BancoDoWebhook banco, RepositorioDeNumeros numeros, SessoesEncerradas sessoes,
			LocksDeConversa locks, Perfil perfil, TratadorDeMensagem tratador, ProcessadorDoAtendimento atendimento) {
		this.banco = banco;
		this.numeros = numeros;
		this.sessoes = sessoes;
		this.locks = locks;
		this.perfil = perfil;
		this.tratador = tratador;
		this.atendimento = atendimento;
	}

	/** Roda em segundo plano, depois de o webhook responder. Nenhuma exceção sai daqui. */
	void processar(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		try {
			processarEvento(numero, payload);
		}
		catch (Exception erro) {
			log.error("Falha ao processar o webhook da instância {}", numero.instancia(), erro);
		}
	}

	/** null se o evento é inválido (presente, mas vazio ou sem ser texto). */
	private static String evento(JsonNode payload) {
		// Sem "event", como o webhook sempre aceitou: vale como mensagem
		if (!payload.has("event")) {
			return "messages.upsert";
		}
		JsonNode evento = payload.get("event");
		if (!evento.isString() || evento.asString().isEmpty()) {
			return null;
		}
		// A Evolution manda "messages.upsert"; com byEvents ou versões antigas, "MESSAGES_UPSERT"
		return evento.asString().toLowerCase(Locale.ROOT).replace('_', '.');
	}

	private static JsonNode objeto(JsonNode no) {
		return no != null && no.isObject() ? no : JSON.createObjectNode();
	}

	private void processarEvento(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		String evento = evento(payload);
		JsonNode data = objeto(payload.get("data"));
		if ("connection.update".equals(evento)) {
			atualizarStatus(numero, data);
			return;
		}
		if ("qrcode.updated".equals(evento)) {
			// D5: aceito e ignorado até a spec que completar os Números (/qr, que é quem o lê)
			log.debug("QR da instância {} ignorado nesta versão", numero.instancia());
			return;
		}
		if (evento == null) {
			log.warn("Evento inválido ({}) da instância {}: ignorado", resumo(payload.get("event")), numero.instancia());
			return;
		}
		if (!"messages.upsert".equals(evento)) {
			log.debug("Evento {} da instância {} ignorado", resumo(payload.get("event")), numero.instancia());
			return;
		}

		JsonNode key = objeto(data.get("key"));
		String waMsgId = texto(key.get("id")) != null && !texto(key.get("id")).isEmpty() ? texto(key.get("id")) : null;
		if (waMsgId == null) {
			log.warn("Mensagem sem key.id na instância {}: segue sem dedupe", numero.instancia());
		}
		else if (!banco.registrarEvento(numero.id(), waMsgId)) {
			log.info("Evento {} repetido na instância {}: ignorado", waMsgId, numero.instancia());
			return;
		}

		String jid = Jids.resolverJid(key);
		if (jid.isEmpty()) {
			return;
		}
		boolean deMim = verdadeiro(key.get("fromMe"));
		String autor = Jids.resolverAutor(key, jid);
		if (perfil.atendimento()) {
			// Quem classifica grupo, fromMe, eco e envio de outro número é o módulo (roteamento.py:372-380)
			atendimento.processar(new MensagemRecebida(numero.id(), numero.instancia(), null, jid, autor, waMsgId, deMim,
					data));
			return;
		}
		tratarNoPessoal(numero, data, key, jid, autor, waMsgId, deMim);
	}

	private void tratarNoPessoal(BancoDoWebhook.NumeroDoWebhook numero, JsonNode data, JsonNode key, String jid,
			String autor, String waMsgId, boolean deMim) {
		// Outro número do bot (fromMe=false aqui) responderia ao que este disse, e vice-versa: loop de envios reais.
		// Ignorada como o eco: sem pendente, sem histórico, sem resposta. Primeira barreira, pelo key.id (o mesmo em
		// todos os aparelhos); a segunda, pelo autor, cobre o envio que não devolveu key.id
		if (!deMim && deOutroNumeroDoBot(waMsgId, key)) {
			log.info("Mensagem {} de outro número do bot na instância {}: ignorada", waMsgId, numero.instancia());
			return;
		}
		if (banco.conversaPorJid(numero.id(), jid).isEmpty()) {
			// fromMe é o próprio celular (ou o eco do bot) falando com alguém: não vira pendente
			if (deMim) {
				return;
			}
			boolean grupo = jid.endsWith("@g.us");
			String pushName = texto(data.get("pushName")) == null ? "" : Jids.limparNome(texto(data.get("pushName")));
			// Em grupo, o pushName é de quem mandou, não do grupo: o apelido fica para o admin definir
			banco.registrarPendente(numero.id(), jid, grupo ? "grupo" : "individual",
					grupo || pushName.isEmpty() ? null : pushName);
			log.info("Ignorada: {} não é uma conversa cadastrada no número {} (registrada como pendente)", jid,
					numero.instancia());
			return;
		}
		locks.comLock(numero.id(), jid, () -> {
			if (deMim) {
				if (waMsgId != null && banco.foiEnviadaPeloBot(numero.id(), waMsgId)) {
					log.debug("Eco do envio {} ignorado", waMsgId);
				}
				// Sem registro: mensagem escrita no próprio celular. Nesta versão, ignorada como sempre
				return null;
			}
			// O envio do outro número só é registrado quando o sendText dele volta, o que pode ser depois da
			// entrega aqui: confere de novo, já depois da espera pelo lock
			if (deOutroNumeroDoBot(waMsgId, key)) {
				log.info("Mensagem {} de outro número do bot na instância {}: ignorada", waMsgId, numero.instancia());
				return null;
			}
			// Relida já com o lock: pode ter mudado (ou sido apagada) enquanto outra mensagem dela era tratada
			Long conversaId = banco.conversaPorJid(numero.id(), jid).orElse(null);
			if (conversaId == null) {
				return null;
			}
			tratador.tratar(new MensagemRecebida(numero.id(), numero.instancia(), conversaId, jid, autor, waMsgId,
					false, data));
			return null;
		});
	}

	private boolean deOutroNumeroDoBot(String waMsgId, JsonNode key) {
		return (waMsgId != null && banco.enviadaPorAlgumNumero(waMsgId)) || autorEDoBot(key);
	}

	/**
	 * A mensagem foi escrita por um número do bot? Em grupo, o autor está em participant/participantAlt; em
	 * individual, em remoteJid/remoteJidAlt (o jid de grupo nunca casa).
	 */
	private boolean autorEDoBot(JsonNode key) {
		Set<String> doBot = null;
		for (String campo : new String[] { "participant", "participantAlt", "remoteJid", "remoteJidAlt" }) {
			String id = Jids.identidade(texto(key.get(campo)));
			if (id != null) {
				if (doBot == null) {
					doBot = banco.idsDeTodosOsNumeros();
				}
				if (doBot.contains(id)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * connection.update (D4): state open/connecting/close vira o status do número; outro, desconhecido. O telefone
	 * vem no wuid, quando vier; se vier como "<id>@lid", é o bot_lid. A sessão encerrada (401 ou loggedout) só sai
	 * com open (35b).
	 */
	private void atualizarStatus(BancoDoWebhook.NumeroDoWebhook numero, JsonNode data) {
		String estado = texto(data.get("state"));
		String status = estado == null ? "desconhecido" : STATUS_DA_EVOLUTION.getOrDefault(estado, "desconhecido");
		if ("open".equals(estado)) {
			sessoes.limpar(numero.instancia());
		}
		else if ("close".equals(estado) && motivoEhLogout(data.get("statusReason"))) {
			sessoes.marcar(numero.instancia());
		}
		String wuid = texto(data.get("wuid"));
		numeros.atualizarStatus(numero.id(), status, Jids.telefoneDoJid(wuid), Jids.lidDoJid(wuid));
		log.info("Instância {}: {}", numero.instancia(), status);
	}

	/** statusReason 401 (número ou texto de dígitos) ou "loggedout" em qualquer caixa (numeros._motivo_da_queda). */
	private static boolean motivoEhLogout(JsonNode motivo) {
		if (motivo == null || motivo.isBoolean()) {
			return false;
		}
		if (motivo.isIntegralNumber()) {
			return motivo.canConvertToLong() && motivo.asLong() == 401;
		}
		if (!motivo.isString() || motivo.asString().isBlank()) {
			return false;
		}
		String texto = motivo.asString().strip();
		if (texto.chars().allMatch(c -> c >= '0' && c <= '9')) {
			return texto.replaceFirst("^0+(?=.)", "").equals("401");
		}
		return texto.toLowerCase(Locale.ROOT).equals("loggedout");
	}

	private static String texto(JsonNode no) {
		return no != null && no.isString() ? no.asString() : null;
	}

	/** O bool() do Python sobre o JSON. */
	private static boolean verdadeiro(JsonNode no) {
		if (no == null || no.isNull()) {
			return false;
		}
		if (no.isBoolean()) {
			return no.asBoolean();
		}
		if (no.isNumber()) {
			return no.decimalValue().signum() != 0;
		}
		if (no.isString()) {
			return !no.asString().isEmpty();
		}
		return no.size() > 0;
	}

	/** O "%.60r" do Python: no máximo 60 caracteres do valor. */
	private static String resumo(JsonNode valor) {
		String texto = valor == null ? "None" : valor.toString();
		return texto.length() > 60 ? texto.substring(0, 60) : texto;
	}
}
