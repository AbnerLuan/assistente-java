package br.com.confirmia.assistente.webhook;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.RespostaDoAgente;
import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import tools.jackson.databind.JsonNode;

/**
 * O {@code _tratar_mensagem} do PESSOAL (roteamento.py:426-520), chamado dentro do lock da conversa: autorização, grupo,
 * áudio e imagem, e o destino. Tudo o que pede LLM fica atrás dos ganchos da spec 10. Todo envio daqui sai pelo
 * {@link CanalDaMensagem}.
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
		JsonNode key = LeituraDoPayload.objeto(data.get("key"));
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
		String pushBruto = LeituraDoPayload.texto(data.get("pushName"));
		String pushName = Jids.limparNome(pushBruto == null ? "" : pushBruto);
		String parteLocal = autorJid.split("@", -1)[0];
		String autorNome = !pushName.isEmpty() ? pushName : !parteLocal.isEmpty() ? parteLocal : "Participante";

		banco.tocarConversa(conversa.id());
		if (!conversa.autorizada()) {
			log.info("Ignorada: conversa {} não autorizada", jid);
			return;
		}

		// Sem telefone conhecido, este número não seria reconhecido como bot pelos outros (filtro de loop): descobre e grava
		// antes de qualquer envio. Com o telefone gravado, não consulta
		Set<String> idsDoBot = numero.telefone() == null || numero.telefone().isEmpty() ? canal.idsDoBot() : null;

		JsonNode message = LeituraDoPayload.objeto(data.get("message"));
		String tipo = LeituraDoPayload.texto(data.get("messageType")) == null ? "" : LeituraDoPayload.texto(data.get("messageType"));

		String texto = "";
		if (tipo.equals("conversation") || tipo.equals("extendedTextMessage")) {
			texto = LeituraDoPayload.textoSimples(data);
		}
		else if (tipo.equals("imageMessage")) {
			texto = LeituraDoPayload.primeiroVerdadeiroComoTexto(LeituraDoPayload.objeto(message.get("imageMessage")).get("caption"));
		}

		if (grupo && !conversa.responderSempre()) {
			// Os ids deste número: menção ao outro número do bot não conta
			if (idsDoBot == null) {
				idsDoBot = canal.idsDoBot();
			}
			JsonNode info = contextoDaMensagem(data, message, tipo);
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
					log.debug("Grupo {}: menções {} não incluem o bot {}", jid, mencoes, idsDoBot);
				}
				return;
			}
			// A menção vira "@<número>" no texto: tira a do bot para não confundir comando nem o agente
			for (String idBot : idsDoBot) {
				texto = texto.replace("@" + idBot.split("@", -1)[0], "");
			}
			// O buraco deixado pela menção vira espaço duplo; as quebras ficam para recuarLinhas
			texto = String.join("\n", PythonTexto.linhas(texto).stream()
					.map(linha -> PythonTexto.strip(ESPACOS.matcher(linha).replaceAll(" ")))
					.toList());
		}
		if (grupo) {
			texto = PythonTexto.recuarLinhas(texto);
		}

		String mensagemId = LeituraDoPayload.texto(key.get("id")) == null ? "" : LeituraDoPayload.texto(key.get("id"));
		var entrada = new Entrada(jid, tipoJid, autorJid, autorNome, "texto", PythonTexto.strip(texto), mensagemId,
				timestamp(data.get("messageTimestamp")), key, null, false);

		if (tipo.equals("imageMessage")) {
			JsonNode imagem = LeituraDoPayload.objeto(message.get("imageMessage"));
			String mimetype = LeituraDoPayload.verdadeiro(imagem.get("mimetype")) ? comoTexto(imagem.get("mimetype")) : "image/jpeg";
			int ponto = mimetype.indexOf(';');
			entrada = new Entrada(jid, tipoJid, autorJid, autorNome, "imagem", entrada.texto(), mensagemId,
					entrada.timestamp(), key, ponto >= 0 ? mimetype.substring(0, ponto) : mimetype, false);
		}
		else if (tipo.equals("audioMessage")) {
			// A duração vem no payload: recusa sem baixar nada. Sem duração não dá para garantir o limite
			JsonNode segundos = LeituraDoPayload.objeto(message.get("audioMessage")).get("seconds");
			if (segundos == null || !segundos.isNumber() || !(0 <= segundos.doubleValue())) {
				canal.enviarTexto(jid, NAO_ENTENDI, conversa.id());
				return;
			}
			if (segundos.doubleValue() > LIMITE_AUDIO_SEGUNDOS) {
				canal.enviarTexto(jid, "Áudio longo demais: o máximo é 2 minutos. Manda um mais curto ou escreve.",
						conversa.id());
				return;
			}
			String transcricao = entrada.texto();
			try {
				byte[] audio = canal.baixarMidia(key);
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
				canal.enviarTexto(jid, NAO_ENTENDI, conversa.id());
				return;
			}
			entrada = entrada.comTexto(transcricao, "audio");
		}
		else if (entrada.texto().isEmpty()) {
			return; // figurinha, vídeo, documento, só uma menção sem texto...
		}

		String destino = conversa.destinoTipo();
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

	/** O {@code str(...)} de um valor do JSON, para o mimetype. */
	private static String comoTexto(JsonNode no) {
		if (no.isString()) {
			return no.asString();
		}
		if (no.isBoolean()) {
			return no.asBoolean() ? "True" : "False";
		}
		return no.toString();
	}

	/** {@code isinstance(x, int)} do Python (bool incluso): inteiro do JSON, Boolean ou null. */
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

	/** roteamento.contexto_da_mensagem: o contextInfo da mensagem do tipo, ou o do nível de data. */
	private static JsonNode contextoDaMensagem(JsonNode data, JsonNode message, String tipo) {
		JsonNode doTipo = LeituraDoPayload.objeto(LeituraDoPayload.objeto(message.get(tipo)).get("contextInfo"));
		return doTipo.size() > 0 ? doTipo : LeituraDoPayload.objeto(data.get("contextInfo"));
	}
}
