package br.com.confirmia.assistente.webhook;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.RespostaDoAgente;
import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.canal.ConversaDaMensagem;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.base.texto.TextoGravavel;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;
import tools.jackson.databind.JsonNode;

/**
 * O tratamento da mensagem no PESSOAL, dentro do lock da conversa: autorização, grupo, áudio e imagem, e o destino (agente ou
 * serviço externo). Todo envio daqui sai pelo {@link CanalDaMensagem}.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class TratadorDoPessoal implements TratadorDeMensagem {

	private static final Logger log = LoggerFactory.getLogger(TratadorDoPessoal.class);
	private static final int LIMITE_AUDIO_SEGUNDOS = 120;
	private static final String NAO_ENTENDI = "Não consegui entender o áudio. Tenta de novo ou escreve.";
	private static final Pattern ESPACOS = Pattern.compile("[ \\t]+");

	private final BancoDoWebhook banco;
	private final Canais canais;
	private final TravasDeEnvio travas;
	private final OrigemDaMensagem origem;
	private final RespostaDoAgente agente;
	private final EncaminhamentoAoServico servico;
	private final Transcritor transcritor;

	TratadorDoPessoal(BancoDoWebhook banco, Canais canais, TravasDeEnvio travas, OrigemDaMensagem origem,
			RespostaDoAgente agente, EncaminhamentoAoServico servico, Transcritor transcritor) {
		this.banco = banco;
		this.canais = canais;
		this.travas = travas;
		this.origem = origem;
		this.agente = agente;
		this.servico = servico;
		this.transcritor = transcritor;
	}

	@Override
	public void tratar(MensagemRecebida m) {
		JsonNode data = m.data();
		JsonNode key = m.key();
		String jid = m.jid();
		var conversa = banco.conversaPorId(m.conversaId()).orElse(null);
		var numero = banco.numeroDoCanal(m.numeroId()).orElse(null);
		if (conversa == null || numero == null) {
			return;
		}
		var canal = new CanalDaMensagem(canais.doNumero(numero), key, numero.id(), numero.instancia(), travas, origem);
		var ctx = new ContextoDaMensagem(conversa, numero, canal);

		boolean grupo = jid.endsWith("@g.us");
		String tipoJid = grupo ? "grupo" : "individual";
		String autorJid = Jids.resolverAutor(key, jid);
		String autorNome = nomeDoAutor(m, autorJid);

		banco.tocarConversa(conversa.id());
		if (!conversa.autorizada()) {
			log.info("Ignorada: conversa {} não autorizada", jid);
			return;
		}
		if (ContextoDoCliente.suspenso()) {
			// Cliente suspenso (spec F4, D14): grava a mensagem e para (antes de qualquer chamada à Evolution, ao transcritor, ao agente ou envio)
			gravarSemResponder(m, ctx, conversa, grupo, autorJid, autorNome);
			return;
		}

		// Sem telefone conhecido, este número não seria reconhecido como bot pelos outros (filtro de loop): descobre e grava
		// antes de qualquer envio. Com o telefone gravado, não consulta
		Set<String> idsDoBot = numero.telefone() == null || numero.telefone().isEmpty() ? canal.idsDoBot() : null;

		JsonNode message = LeituraDoPayload.objeto(data.get("message"));
		String tipo = m.tipo();
		String texto = textoDoTipo(m, message, tipo);

		if (grupo && !conversa.responderSempre()) {
			// Os ids deste número: menção ao outro número do bot não conta
			if (idsDoBot == null) {
				idsDoBot = canal.idsDoBot();
			}
			var semAMencao = textoSeChamouOBot(m, message, tipo, texto, idsDoBot);
			if (semAMencao.isEmpty()) {
				return;
			}
			texto = semAMencao.get();
		}
		if (grupo) {
			texto = PythonTexto.recuarLinhas(texto);
		}

		var entrada = entradaDeTexto(m, tipoJid, autorJid, autorNome, texto);

		if (tipo.equals("imageMessage")) {
			entrada = entradaDeImagem(entrada, message);
		}
		else if (tipo.equals("audioMessage")) {
			var comAudio = entradaDeAudio(entrada, message, canal, conversa.id(), grupo);
			if (comAudio.isEmpty()) {
				return;
			}
			entrada = comAudio.get();
		}
		else if (entrada.texto().isEmpty()) {
			return; // figurinha, vídeo, documento, só uma menção sem texto...
		}
		entregar(ctx, entrada, conversa.destinoTipo(), jid);
	}

	/**
	 * A mensagem de um cliente suspenso: onde hoje o turno a gravaria (conversa de agente; em grupo só com "responder sempre", porque saber da menção exigiria
	 * perguntar à Evolution), sem transcrever o áudio (fica o marcador) nem baixar a imagem.
	 */
	private void gravarSemResponder(MensagemRecebida m, ContextoDaMensagem ctx, ConversaDaMensagem conversa, boolean grupo, String autorJid, String autorNome) {
		if (!"AGENTE".equals(conversa.destinoTipo()) || (grupo && !conversa.responderSempre())) {
			return;
		}
		JsonNode message = LeituraDoPayload.objeto(m.data().get("message"));
		String tipo = m.tipo();
		String texto = textoDoTipo(m, message, tipo);
		if (grupo) {
			texto = PythonTexto.recuarLinhas(texto);
		}
		var entrada = entradaDeTexto(m, grupo ? "grupo" : "individual", autorJid, autorNome, texto);
		if (tipo.equals("imageMessage")) {
			entrada = entradaDeImagem(entrada, message);
		}
		else if (tipo.equals("audioMessage")) {
			entrada = entrada.comTexto("", "audio");
		}
		else if (entrada.texto().isEmpty()) {
			return;
		}
		agente.gravarSemResponder(ctx, entrada);
	}

	/** A entrada de texto da mensagem (a base do que o tipo acrescenta: imagem, áudio). */
	private static Entrada entradaDeTexto(MensagemRecebida m, String tipoJid, String autorJid, String autorNome, String texto) {
		return new Entrada(m.jid(), tipoJid, autorJid, autorNome, "texto", PythonTexto.strip(TextoGravavel.semNul(texto)), m.idNoPayload(),
				timestamp(m.data().get("messageTimestamp")), m.key(), null, false);
	}

	/** O nome do autor para o prompt: o pushName limpo, ou a parte local do jid, ou "Participante". */
	private static String nomeDoAutor(MensagemRecebida m, String autorJid) {
		String pushBruto = m.nomeBruto();
		String pushName = Jids.limparNome(pushBruto == null ? "" : pushBruto);
		String parteLocal = autorJid.split("@", -1)[0];
		return !pushName.isEmpty() ? pushName : !parteLocal.isEmpty() ? parteLocal : "Participante";
	}

	/** O texto que o tipo da mensagem carrega: o da conversa ou a legenda da imagem; vazio nos demais. */
	private static String textoDoTipo(MensagemRecebida m, JsonNode message, String tipo) {
		if (tipo.equals("conversation") || tipo.equals("extendedTextMessage")) {
			return m.textoSimples();
		}
		if (tipo.equals("imageMessage")) {
			return LeituraDoPayload
					.primeiroVerdadeiroComoTexto(LeituraDoPayload.objeto(message.get("imageMessage")).get("caption"));
		}
		return "";
	}

	/**
	 * Em grupo sem "responder sempre": o texto sem a menção ao bot, ou vazio se a mensagem não chamou o bot (nem foi resposta
	 * a ele) e deve ser ignorada.
	 */
	private static Optional<String> textoSeChamouOBot(MensagemRecebida m, JsonNode message, String tipo, String texto,
			Set<String> idsDoBot) {
		JsonNode info = contextoDaMensagem(m.data(), message, tipo);
		Set<String> mencoes = new HashSet<>();
		JsonNode listaDeMencoes = info.get("mentionedJid");
		if (listaDeMencoes != null && listaDeMencoes.isArray()) {
			for (JsonNode mencao : listaDeMencoes) {
				if (mencao.isString()) {
					mencoes.add(mencao.asString());
				}
			}
		}
		boolean chamou = idsDoBot.stream().anyMatch(mencoes::contains);
		String participante = LeituraDoPayload.texto(info.get("participant"));
		boolean respondeu = participante != null && idsDoBot.contains(participante);
		if (!(chamou || respondeu)) {
			if (!mencoes.isEmpty()) {
				log.debug("Grupo {}: menções {} não incluem o bot {}", m.jid(), mencoes, idsDoBot);
			}
			return Optional.empty();
		}
		// A menção vira "@<número>" no texto: tira a do bot para não confundir comando nem o agente
		for (String idBot : idsDoBot) {
			texto = texto.replace("@" + idBot.split("@", -1)[0], "");
		}
		// O buraco deixado pela menção vira espaço duplo; as quebras ficam para recuarLinhas
		return Optional.of(String.join("\n", PythonTexto.linhas(texto).stream()
				.map(linha -> PythonTexto.strip(ESPACOS.matcher(linha).replaceAll(" ")))
				.toList()));
	}

	/** A entrada de imagem: o texto é a legenda e o tipo de mídia é o mimetype sem parâmetros (padrão image/jpeg). */
	private static Entrada entradaDeImagem(Entrada texto, JsonNode message) {
		JsonNode imagem = LeituraDoPayload.objeto(message.get("imageMessage"));
		String mimetype = LeituraDoPayload.verdadeiro(imagem.get("mimetype")) ? comoTexto(imagem.get("mimetype")) : "image/jpeg";
		int ponto = mimetype.indexOf(';');
		return new Entrada(texto.jid(), texto.tipoJid(), texto.autorJid(), texto.autorNome(), "imagem", texto.texto(),
				texto.mensagemId(), texto.timestamp(), texto.key(), ponto >= 0 ? mimetype.substring(0, ponto) : mimetype, false);
	}

	/**
	 * A entrada de áudio com a transcrição, ou vazio depois de avisar o usuário (áudio longo, sem duração ou sem transcrição).
	 * A duração vem no payload: recusa sem baixar nada.
	 */
	private Optional<Entrada> entradaDeAudio(Entrada base, JsonNode message, CanalDaMensagem canal, long conversaId, boolean grupo) {
		String jid = base.jid();
		JsonNode segundos = LeituraDoPayload.objeto(message.get("audioMessage")).get("seconds");
		if (segundos == null || !segundos.isNumber() || !(0 <= segundos.doubleValue())) {
			canal.enviarTexto(jid, NAO_ENTENDI, conversaId);
			return Optional.empty();
		}
		if (segundos.doubleValue() > LIMITE_AUDIO_SEGUNDOS) {
			canal.enviarTexto(jid, "Áudio longo demais: o máximo é 2 minutos. Manda um mais curto ou escreve.", conversaId);
			return Optional.empty();
		}
		String transcricao = base.texto();
		try {
			byte[] audio = canal.baixarMidia(base.key());
			// Vazio: o canal recusou (instância do outro perfil); o transcritor nem é chamado
			transcricao = audio.length > 0 ? transcritor.transcrever(audio) : "";
		}
		catch (Exception erro) {
			log.error("Falha ao baixar ou transcrever o áudio", erro);
		}
		if (grupo) {
			transcricao = PythonTexto.recuarLinhas(transcricao);
		}
		if (transcricao.isEmpty()) {
			canal.enviarTexto(jid, NAO_ENTENDI, conversaId);
			return Optional.empty();
		}
		return Optional.of(base.comTexto(transcricao, "audio"));
	}

	/** Entrega ao destino da conversa: o agente, o serviço externo, ou só o aviso se o destino não é válido. */
	private void entregar(ContextoDaMensagem ctx, Entrada entrada, String destino, String jid) {
		if ("AGENTE".equals(destino)) {
			agente.responder(ctx, entrada);
		}
		else if ("SERVICO".equals(destino)) {
			servico.encaminhar(ctx, entrada);
		}
		else {
			log.warn("Conversa {} autorizada, mas sem destino válido ({})", jid, destino == null ? "None" : PythonTexto.repr(destino));
		}
	}

	/** O valor do JSON como texto, para o mimetype (booleano vira "True"/"False", como o mimetype sempre foi gravado). */
	private static String comoTexto(JsonNode no) {
		if (no.isString()) {
			return no.asString();
		}
		if (no.isBoolean()) {
			return no.asBoolean() ? "True" : "False";
		}
		return no.toString();
	}

	/** O {@code messageTimestamp} como o serviço externo o recebe: inteiro (Long ou BigInteger), Boolean tal qual, ou null. */
	private static Object timestamp(JsonNode no) {
		if (no == null) {
			return null;
		}
		if (no.isBoolean()) {
			return no.asBoolean();
		}
		if (no.isIntegralNumber()) {
			return no.canConvertToLong() ? (Object) no.longValue() : no.bigIntegerValue();
		}
		return null;
	}

	/** O contextInfo da mensagem do tipo, ou o do nível de data. */
	private static JsonNode contextoDaMensagem(JsonNode data, JsonNode message, String tipo) {
		JsonNode doTipo = LeituraDoPayload.objeto(LeituraDoPayload.objeto(message.get(tipo)).get("contextInfo"));
		return doTipo.size() > 0 ? doTipo : LeituraDoPayload.objeto(data.get("contextInfo"));
	}
}
