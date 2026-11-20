package br.com.confirmia.assistente.webhook;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.LocksDeConversa;
import br.com.confirmia.assistente.nucleo.TravasDeEnvio;
import br.com.confirmia.assistente.numeros.banco.Lids;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.conexao.MaquinaDeConexao;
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

	private final BancoDoWebhook banco;
	private final MaquinaDeConexao conexao;
	private final LocksDeConversa locks;
	private final Perfil perfil;
	private final TratadorDeMensagem tratador;
	private final ProcessadorDoAtendimento atendimento;
	private final TravasDeEnvio travas;
	private final OrigemDaMensagem origem;

	ProcessadorDoWebhook(BancoDoWebhook banco, MaquinaDeConexao conexao,
			LocksDeConversa locks, Perfil perfil, TratadorDeMensagem tratador, ProcessadorDoAtendimento atendimento,
			TravasDeEnvio travas, OrigemDaMensagem origem) {
		this.travas = travas;
		this.origem = origem;
		this.banco = banco;
		this.conexao = conexao;
		this.locks = locks;
		this.perfil = perfil;
		this.tratador = tratador;
		this.atendimento = atendimento;
	}

	/** O que falta de um evento de conversa depois da fila: o tratamento sob o lock, com a vaga já reservada. */
	interface Fase2 {

		/** Espera a vez no lock e trata. Nenhuma exceção sai daqui. */
		void executar();

		/** Devolve a vaga reservada, se a fase 2 nunca vai rodar. */
		void abandonar();
	}

	/** Roda em segundo plano, depois de o webhook responder. Nenhuma exceção sai daqui. */
	void processar(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		Fase2 resto = preparar(numero, payload);
		if (resto != null) {
			resto.executar();
		}
	}

	/**
	 * A chave da fila da conversa (spec 08, D7): o jid do messages.upsert, calculado sem banco. Null para o que não entra
	 * em fila (outros eventos, evento sem jid válido).
	 */
	String jidDaFila(JsonNode payload) {
		if (!"messages.upsert".equals(evento(payload))) {
			return null;
		}
		JsonNode key = objeto(objeto(payload.get("data")).get("key"));
		String jid = Jids.resolverJid(key);
		return jid.isEmpty() ? null : jid;
	}

	/**
	 * Tudo até a vaga do lock (dedupe, conferências, pendente); devolve a fase 2, ou null se o evento acabou aqui. Na fila da
	 * conversa, só este trecho é serializado: o lock em si é reservado na ordem de chegada e esperado fora dela.
	 */
	Fase2 preparar(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		try {
			return prepararEvento(numero, payload);
		}
		catch (Exception erro) {
			log.error("Falha ao processar o webhook da instância {}", numero.instancia(), erro);
			return null;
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

	private Fase2 prepararEvento(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		String evento = evento(payload);
		JsonNode data = objeto(payload.get("data"));
		if ("connection.update".equals(evento)) {
			conexao.atualizarStatus(numeroDaMaquina(numero), data);
			return null;
		}
		if ("qrcode.updated".equals(evento)) {
			conexao.guardarQr(numeroDaMaquina(numero), data);
			return null;
		}
		if (evento == null) {
			log.warn("Evento inválido ({}) da instância {}: ignorado", resumo(payload.get("event")), numero.instancia());
			return null;
		}
		if (!"messages.upsert".equals(evento)) {
			log.debug("Evento {} da instância {} ignorado", resumo(payload.get("event")), numero.instancia());
			return null;
		}

		JsonNode key = objeto(data.get("key"));
		String waMsgId = texto(key.get("id")) != null && !texto(key.get("id")).isEmpty() ? texto(key.get("id")) : null;
		if (waMsgId == null) {
			log.warn("Mensagem sem key.id na instância {}: segue sem dedupe", numero.instancia());
		}
		else if (!banco.registrarEvento(numero.id(), waMsgId)) {
			log.info("Evento {} repetido na instância {}: ignorado", waMsgId, numero.instancia());
			return null;
		}

		String jid = Jids.resolverJid(key);
		if (jid.isEmpty()) {
			return null;
		}
		boolean deMim = verdadeiro(key.get("fromMe"));
		String autor = Jids.resolverAutor(key, jid);
		if (perfil.atendimento()) {
			// Quem classifica grupo, fromMe, eco e envio de outro número é o módulo (roteamento.py:372-380)
			atendimento.processar(new MensagemRecebida(numero.id(), numero.instancia(), null, jid, autor, waMsgId, deMim,
					data));
			return null;
		}
		return tratarNoPessoal(numero, data, key, jid, autor, waMsgId, deMim);
	}

	private Fase2 tratarNoPessoal(BancoDoWebhook.NumeroDoWebhook numero, JsonNode data, JsonNode key, String jid,
			String autor, String waMsgId, boolean deMim) {
		// Outro número do bot (fromMe=false aqui) responderia ao que este disse, e vice-versa: loop de envios reais.
		// Ignorada como o eco: sem pendente, sem histórico, sem resposta. Primeira barreira, pelo key.id (o mesmo em
		// todos os aparelhos), que não depende de telefone nem LID conhecidos; a segunda, pelo autor, cobre o envio que não
		// devolveu key.id; a terceira, o envio de outro número que ainda está no ar (o POST dele não voltou)
		if (!deMim && (origem.deOutroNumeroDoBot(waMsgId, key) || ecoDeEnvioEmCurso(numero, jid, data))) {
			log.info("Mensagem {} de outro número do bot na instância {}: ignorada", waMsgId, numero.instancia());
			return null;
		}
		if (banco.conversaPorJid(numero.id(), jid).isEmpty()) {
			// fromMe é o próprio celular (ou o eco do bot) falando com alguém: não vira pendente
			if (deMim) {
				return null;
			}
			boolean grupo = jid.endsWith("@g.us");
			String pushName = texto(data.get("pushName")) == null ? "" : Jids.limparNome(texto(data.get("pushName")));
			// Em grupo, o pushName é de quem mandou, não do grupo: o apelido fica para o admin definir
			banco.registrarPendente(numero.id(), jid, grupo ? "grupo" : "individual",
					grupo || pushName.isEmpty() ? null : pushName);
			log.info("Ignorada: {} não é uma conversa cadastrada no número {} (registrada como pendente)", jid,
					numero.instancia());
			return null;
		}
		// Entra na fila do lock agora, na ordem de chegada; quem espera a vez é a fase 2 (spec 08, D7)
		var reserva = locks.reservar(numero.id(), jid);
		return new Fase2() {

			@Override
			public void executar() {
				try {
					reserva.executar(() -> {
						tratarSobOLock(numero, data, key, jid, autor, waMsgId, deMim);
						return null;
					});
				}
				catch (Exception erro) {
					log.error("Falha ao processar o webhook da instância {}", numero.instancia(), erro);
				}
			}

			@Override
			public void abandonar() {
				reserva.cancelar();
			}
		};
	}

	private void tratarSobOLock(BancoDoWebhook.NumeroDoWebhook numero, JsonNode data, JsonNode key, String jid,
			String autor, String waMsgId, boolean deMim) {
		if (deMim) {
			if (waMsgId != null && banco.foiEnviadaPeloBot(numero.id(), waMsgId)) {
				log.debug("Eco do envio {} ignorado", waMsgId);
			}
			// Sem registro: mensagem escrita no próprio celular. Nesta versão, ignorada como sempre
			return;
		}
		// O envio do outro número só é registrado quando o sendText dele volta, o que pode ser depois da entrega aqui:
		// confere de novo, já depois da espera pelo lock (e o CanalDaMensagem confere outra vez antes de cada envio)
		if (origem.deOutroNumeroDoBot(waMsgId, key) || ecoDeEnvioEmCurso(numero, jid, data)) {
			log.info("Mensagem {} de outro número do bot na instância {}: ignorada", waMsgId, numero.instancia());
			return;
		}
		// Relida já com o lock: pode ter mudado (ou sido apagada) enquanto outra mensagem dela era tratada
		Long conversaId = banco.conversaPorJid(numero.id(), jid).orElse(null);
		if (conversaId == null) {
			return;
		}
		tratador.tratar(new MensagemRecebida(numero.id(), numero.instancia(), conversaId, jid, autor, waMsgId, false, data));
	}

	/**
	 * A mensagem é o texto que outro número do bot está enviando agora para cá (o POST ainda não voltou, então o key.id dele
	 * ainda não está em mensagem_enviada)? Em grupo, o destino do envio é o próprio grupo; em individual, o telefone ou o LID
	 * deste número (roteamento._eco_de_envio_em_curso).
	 */
	private boolean ecoDeEnvioEmCurso(BancoDoWebhook.NumeroDoWebhook numero, String jid, JsonNode data) {
		String texto = JsonPython.textoSimples(data);
		if (texto.isEmpty()) {
			return false;
		}
		Set<String> destinos = new HashSet<>();
		if (jid.endsWith("@g.us")) {
			destinos.add(jid);
		}
		else {
			String telefone = numero.telefone() == null ? "" : numero.telefone().replaceAll("[^0-9]", "");
			if (!telefone.isEmpty()) {
				destinos.add(Jids.identidade(telefone + "@s.whatsapp.net"));
			}
			destinos.add(Jids.identidade(Lids.normalizarLid(numero.botLid())));
			destinos.remove(null);
		}
		for (var curso : travas.emCurso()) {
			if (curso.numeroId() != numero.id() && curso.texto().equals(texto)
					&& (destinos.contains(curso.jid()) || destinos.contains(Jids.identidade(curso.jid())))) {
				return true;
			}
		}
		return false;
	}

	/** A máquina da conexão (spec 07) só usa o id e a instância: o resto do número é dela (estado) e do banco. */
	private static Numero numeroDaMaquina(BancoDoWebhook.NumeroDoWebhook numero) {
		return new Numero(numero.id(), numero.instancia(), null, null, null, null, null, false, numero.ativo(), null, null,
				null, 0);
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
