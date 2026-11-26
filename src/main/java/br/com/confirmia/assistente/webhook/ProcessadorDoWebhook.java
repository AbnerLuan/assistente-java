package br.com.confirmia.assistente.webhook;

import java.util.Locale;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.conexao.MaquinaDeConexao;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;

import tools.jackson.databind.JsonNode;

/**
 * O tratamento do evento da Evolution, em segundo plano depois da resposta. Para no ponto em que a
 * mensagem seria tratada: o {@link TratadorDeMensagem} (PESSOAL) e o {@link ProcessadorDoAtendimento} (ATENDIMENTO).
 * Nenhuma exceção sai daqui: o fim do evento é o {@link Desfecho}, que quem o executa marca na {@link CaixaDoWebhook}. O dedupe
 * do evento de mensagem não é mais daqui: a chegada o decide ao gravar na caixa (spec F3, F3c).
 */
@Component
class ProcessadorDoWebhook {

	private static final Logger log = LoggerFactory.getLogger(ProcessadorDoWebhook.class);

	private final BancoDoWebhook banco;
	private final MaquinaDeConexao conexao;
	private final LocksDeConversa locks;
	private final Perfil perfil;
	private final TratadorDeMensagem tratador;
	private final ProcessadorDoAtendimento atendimento;
	private final OrigemDaMensagem origem;

	ProcessadorDoWebhook(BancoDoWebhook banco, MaquinaDeConexao conexao,
			LocksDeConversa locks, Perfil perfil, TratadorDeMensagem tratador, ProcessadorDoAtendimento atendimento,
			OrigemDaMensagem origem) {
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

		/**
		 * Espera a vez no lock e trata. Nenhuma exceção sai daqui. {@code reprocesso}: o evento já foi tentado antes (o PESSOAL confere,
		 * sob o lock, se a resposta já saiu).
		 */
		Desfecho executar(boolean reprocesso);

		/** Devolve a vaga reservada, se a fase 2 nunca vai rodar. */
		void abandonar();
	}

	/** O que a fase 1 deixou: o evento acabou ({@code desfecho}) ou falta a fase 2 ({@code resto}; então o {@code desfecho} não vale). */
	record Preparo(Desfecho desfecho, @Nullable Fase2 resto) {
	}

	/** Roda em segundo plano, depois de o webhook responder. Nenhuma exceção sai daqui. */
	Desfecho processar(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload, boolean reprocesso) {
		Preparo preparo = preparar(numero, payload);
		return preparo.resto() == null ? preparo.desfecho() : preparo.resto().executar(reprocesso);
	}

	/**
	 * O {@code key.id} do {@code messages.upsert}: o que põe o evento na caixa de entrada. Null para os outros eventos (conexão, QR, inválido)
	 * e para mensagem sem id, que seguem "no máximo uma vez".
	 */
	String idDaCaixa(JsonNode payload) {
		if (!"messages.upsert".equals(evento(payload))) {
			return null;
		}
		return LeituraDoPayload.idDaMensagem(LeituraDoPayload.objeto(LeituraDoPayload.objeto(payload.get("data")).get("key")));
	}

	/**
	 * A chave da fila da conversa: o jid do messages.upsert, calculado sem banco. Null para o que não entra
	 * em fila (outros eventos, evento sem jid válido).
	 */
	String jidDaFila(JsonNode payload) {
		if (!"messages.upsert".equals(evento(payload))) {
			return null;
		}
		JsonNode key = LeituraDoPayload.objeto(LeituraDoPayload.objeto(payload.get("data")).get("key"));
		String jid = Jids.resolverJid(key);
		return jid.isEmpty() ? null : jid;
	}

	/**
	 * Tudo até a vaga do lock (conferências, pendente); devolve a fase 2, ou o desfecho se o evento acabou aqui. Na fila da
	 * conversa, só este trecho é serializado: o lock em si é reservado na ordem de chegada e esperado fora dela.
	 */
	Preparo preparar(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		try {
			Fase2 resto = prepararEvento(numero, payload);
			return resto == null ? new Preparo(Desfecho.TRATADO, null) : new Preparo(Desfecho.TRATADO, resto);
		}
		catch (Exception erro) {
			log.error("Falha ao processar o webhook da instância {}", numero.instancia(), erro);
			return new Preparo(CaixaDoWebhook.deDesligamento(erro) ? Desfecho.INTERROMPIDO : Desfecho.FALHOU, null);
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

	private Fase2 prepararEvento(BancoDoWebhook.NumeroDoWebhook numero, JsonNode payload) {
		String evento = evento(payload);
		JsonNode data = LeituraDoPayload.objeto(payload.get("data"));
		if ("connection.update".equals(evento)) {
			conexao.atualizarStatus(numeroDaMaquina(numero), data);
			return null;
		}
		if ("qrcode.updated".equals(evento)) {
			conexao.guardarQr(numeroDaMaquina(numero), data);
			return null;
		}
		if (evento == null) {
			log.warn("Evento inválido ({}) da instância {}: ignorado", LeituraDoPayload.resumo(payload.get("event")), numero.instancia());
			return null;
		}
		if (!"messages.upsert".equals(evento)) {
			log.debug("Evento {} da instância {} ignorado", LeituraDoPayload.resumo(payload.get("event")), numero.instancia());
			return null;
		}

		JsonNode key = LeituraDoPayload.objeto(data.get("key"));
		String waMsgId = LeituraDoPayload.idDaMensagem(key);
		if (waMsgId == null) {
			log.warn("Mensagem sem key.id na instância {}: segue sem dedupe", numero.instancia());
		}

		String jid = Jids.resolverJid(key);
		if (jid.isEmpty()) {
			return null;
		}
		if (ContextoDoCliente.suspenso()) {
			// Cliente suspenso (spec F4, D14): o evento segue até a gravação da mensagem (quem grava decide o que cabe) e para ali, sem responder. Só o id vai ao log
			log.info("webhook de cliente {} (suspenso): gravado sem responder", ContextoDoCliente.exigir().valor());
		}
		boolean deMim = verdadeiro(key.get("fromMe"));
		String autor = Jids.resolverAutor(key, jid);
		if (perfil.atendimento()) {
			// Quem classifica grupo, fromMe, eco e envio de outro número é o módulo (grupo, fromMe, eco, envio de outro número)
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
			String pushBruto = LeituraDoPayload.texto(data.get("pushName"));
			String pushName = pushBruto == null ? "" : Jids.limparNome(pushBruto);
			// Em grupo, o pushName é de quem mandou, não do grupo: o apelido fica para o admin definir
			banco.registrarPendente(numero.id(), jid, grupo ? "grupo" : "individual",
					grupo || pushName.isEmpty() ? null : pushName);
			log.info("Ignorada: {} não é uma conversa cadastrada no número {} (registrada como pendente)", jid,
					numero.instancia());
			return null;
		}
		// Entra na fila do lock agora, na ordem de chegada; quem espera a vez é a fase 2
		var reserva = locks.reservar(numero.id(), jid);
		return new Fase2() {

			@Override
			public Desfecho executar(boolean reprocesso) {
				try {
					reserva.executar(() -> {
						tratarSobOLock(numero, data, key, jid, autor, waMsgId, deMim, reprocesso);
						return null;
					});
					return Desfecho.TRATADO;
				}
				catch (Exception erro) {
					log.error("Falha ao processar o webhook da instância {}", numero.instancia(), erro);
					return CaixaDoWebhook.deDesligamento(erro) ? Desfecho.INTERROMPIDO : Desfecho.FALHOU;
				}
			}

			@Override
			public void abandonar() {
				reserva.cancelar();
			}
		};
	}

	private void tratarSobOLock(BancoDoWebhook.NumeroDoWebhook numero, JsonNode data, JsonNode key, String jid,
			String autor, String waMsgId, boolean deMim, boolean reprocesso) {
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
		// Reprocesso (D17): o PESSOAL só grava a mensagem do usuário depois da resposta, sem wa_msg_id; a garantia 8 grava a mensagem_enviada antes
		// de soltar o lock, então uma resposta enviada depois da chegada do evento é a deste turno (pode pular um evento cuja conversa recebeu outra
		// resposta depois dele: aceito, nunca duplica resposta nem custo)
		if (reprocesso && waMsgId != null && banco.respostaJaEnviada(numero.id(), waMsgId, conversaId)) {
			log.warn("Evento {} reprocessado na conversa {}: a resposta já foi enviada, o turno não roda de novo", waMsgId, conversaId);
			return;
		}
		tratador.tratar(new MensagemRecebida(numero.id(), numero.instancia(), conversaId, jid, autor, waMsgId, false, data));
	}

	/** Delegada à {@link OrigemDaMensagem}, que o módulo do atendimento também usa . */
	private boolean ecoDeEnvioEmCurso(BancoDoWebhook.NumeroDoWebhook numero, String jid, JsonNode data) {
		return origem.ecoDeEnvioEmCurso(numero.id(), numero.telefone(), numero.botLid(), jid, data);
	}

	/** A máquina da conexão só usa o id e a instância: o resto do número é dela (estado) e do banco. */
	private static Numero numeroDaMaquina(BancoDoWebhook.NumeroDoWebhook numero) {
		return new Numero(numero.id(), numero.instancia(), null, null, null, null, null, false, numero.ativo(), null, null,
				null, 0);
	}

	/**
	 * "Verdadeiro" do JSON (número diferente de zero, texto e coleção não vazios). Difere de {@link LeituraDoPayload#verdadeiro} só
	 * para NaN e infinito, que aqui lançam (o evento é descartado com log de erro): fica assim até a spec que tira a coerção.
	 */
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

}
