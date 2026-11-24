package br.com.confirmia.assistente.webhook;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import tools.jackson.databind.JsonNode;

/**
 * O canal do número para responder a uma mensagem recebida. O envio de outro número do bot só é
 * registrado quando o sendText dele volta, e o telefone dele só quando idsDoBot o descobre: os dois podem acontecer enquanto
 * esta resposta é gerada. Por isso, dentro da trava de envio do destino, a origem é conferida de novo imediatamente antes de
 * cada envio, e a resposta a outro número do bot é descartada.
 */
public final class CanalDaMensagem implements CanalDoNumero {

	private static final Logger log = LoggerFactory.getLogger(CanalDaMensagem.class);

	private final CanalDoNumero canal;
	private final JsonNode key;
	private final long numeroId;
	private final String instancia;
	private final TravasDeEnvio travas;
	private final OrigemDaMensagem origem;

	CanalDaMensagem(CanalDoNumero canal, JsonNode key, long numeroId, String instancia, TravasDeEnvio travas,
			OrigemDaMensagem origem) {
		this.canal = canal;
		this.key = key;
		this.numeroId = numeroId;
		this.instancia = instancia;
		this.travas = travas;
		this.origem = origem;
	}

	private String waMsgId() {
		return LeituraDoPayload.idDaMensagem(key);
	}

	private boolean podeResponder() {
		try {
			return !origem.deOutroNumeroDoBot(waMsgId(), key);
		}
		catch (Exception erro) {
			// Sem conseguir conferir, não envia: um envio a mais pode ser o começo de um loop
			log.error("Falha ao conferir a origem da mensagem {}", waMsgId(), erro);
			return false;
		}
	}

	@Override
	public Envio enviarTexto(String jid, String texto, Long conversaId) {
		return enviarConferindoAOrigem(jid, texto, () -> canal.enviarTexto(jid, texto, conversaId));
	}

	@Override
	public Envio enviarTextoSemLock(String jid, String texto, Long conversaId) {
		return enviarConferindoAOrigem(jid, texto, () -> canal.enviarTextoSemLock(jid, texto, conversaId));
	}

	/**
	 * Com a trava de envio do jid: se outro número está enviando para cá, a conferência espera o registro do envio dele; e o
	 * nosso envio fica visível aos outros até ser registrado. A origem é conferida de novo imediatamente antes de enviar.
	 */
	private Envio enviarConferindoAOrigem(String jid, String texto, Supplier<Envio> envio) {
		return travas.comTrava(jid, numeroId, texto, () -> {
			if (!podeResponder()) {
				log.info("Resposta à mensagem {} descartada: ela é de outro número do bot (instância {})", waMsgId(), instancia);
				return new Envio(false, null);
			}
			return envio.get();
		});
	}

	@Override
	public Digitando digitando(String jid) {
		return canal.digitando(jid);
	}

	@Override
	public byte[] baixarMidia(JsonNode chave) {
		return canal.baixarMidia(chave);
	}

	@Override
	public Map<String, String> verificarWhatsapp(List<String> telefones) {
		return canal.verificarWhatsapp(telefones);
	}

	@Override
	public Set<String> idsDoBot() {
		return canal.idsDoBot();
	}
}
