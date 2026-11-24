package br.com.confirmia.assistente.webhook;

import java.util.HashSet;
import java.util.Set;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.numeros.banco.Lids;
import tools.jackson.databind.JsonNode;

/** A mensagem foi escrita por um número do bot? (roteamento._de_outro_numero_do_bot e numeros.autor_e_do_bot) */
@Component
public class OrigemDaMensagem {

	private final BancoDoWebhook banco;
	private final TravasDeEnvio travas;

	OrigemDaMensagem(BancoDoWebhook banco, TravasDeEnvio travas) {
		this.banco = banco;
		this.travas = travas;
	}

	public boolean deOutroNumeroDoBot(String waMsgId, JsonNode key) {
		return (waMsgId != null && banco.enviadaPorAlgumNumero(waMsgId)) || autorEDoBot(key);
	}

	/**
	 * Em grupo, o autor está em participant/participantAlt; em individual, em remoteJid/remoteJidAlt (o jid de grupo nunca
	 * casa).
	 */
	boolean autorEDoBot(JsonNode key) {
		Set<String> doBot = null;
		for (String campo : new String[]{"participant", "participantAlt", "remoteJid", "remoteJidAlt"}) {
			String id = Jids.identidade(LeituraDoPayload.texto(key.get(campo)));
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
	 * A mensagem é o texto que outro número do bot está enviando agora para cá (o POST ainda não voltou, então o key.id dele ainda
	 * não está em mensagem_enviada)? Em grupo, o destino do envio é o próprio grupo; em individual, o telefone ou o LID deste
	 * número (roteamento._eco_de_envio_em_curso). Usado pelo PESSOAL e pelo módulo do atendimento (spec 12a).
	 */
	public boolean ecoDeEnvioEmCurso(long numeroId, String telefoneDoNumero, String botLid, String jid, JsonNode data) {
		String texto = LeituraDoPayload.textoSimples(data);
		if (texto.isEmpty()) {
			return false;
		}
		Set<String> destinos = new HashSet<>();
		if (jid.endsWith("@g.us")) {
			destinos.add(jid);
		}
		else {
			String telefone = telefoneDoNumero == null ? "" : telefoneDoNumero.replaceAll("[^0-9]", "");
			if (!telefone.isEmpty()) {
				destinos.add(Jids.identidade(telefone + "@s.whatsapp.net"));
			}
			destinos.add(Jids.identidade(Lids.normalizarLid(botLid)));
			destinos.remove(null);
		}
		for (var curso : travas.emCurso()) {
			if (curso.numeroId() != numeroId && curso.texto().equals(texto)
					&& (destinos.contains(curso.jid()) || destinos.contains(Jids.identidade(curso.jid())))) {
				return true;
			}
		}
		return false;
	}
}
