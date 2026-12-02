package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A mensagem da agenda ao contato (AG4: a aprovação, o vencimento e a resposta da recuperação). Reserva {@code (evento, tipo)} em {@code agenda_envio} antes de enviar (sai no máximo uma vez,
 * garantia 6) e envia pelo {@link EnvioNaConversa}: lock da conversa, trava de envio, {@code mensagem_enviada} gravada pelo canal e a mensagem registrada ainda sob o lock, sem mudar o estado
 * da conversa (garantia 8). Nunca lança; o texto e a resposta da Evolution não vão a log.
 */
@Component
@NoPerfilAtendimento
class MensagemAoContatoDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(MensagemAoContatoDaAgenda.class);
	private static final Duration ESPERA_DO_LOCK = Duration.ofSeconds(30);

	/** O desfecho: {@code enviada}, {@code falhou}, {@code incerta}, ou {@code pulada} se o efeito já estava reservado (nada se reenvia). */
	static final String PULADA = "pulada";

	private final EnviosDaAgenda envios;
	private final EnvioNaConversa envio;
	private final EstadoDaConversa estado;

	MensagemAoContatoDaAgenda(EnviosDaAgenda envios, EnvioNaConversa envio, EstadoDaConversa estado) {
		this.envios = envios;
		this.envio = envio;
		this.estado = estado;
	}

	String enviar(long eventoId, long numeroId, long conversaId, String jid, String tipo, String texto) {
		var reserva = envios.reservar(eventoId, numeroId, tipo);
		if (reserva.isEmpty()) {
			return PULADA;
		}
		long id = reserva.get();
		try {
			var resultado = envio.enviarNaConversa(conversaId, texto, waMsgId -> {
				estado.registrarMensagemDaAgenda(new ConversaDoModulo(conversaId, numeroId, jid, "", true, "MODULO", EstadoDaConversa.NOME), texto, waMsgId,
						tipo);
				return 0L;
			}, ESPERA_DO_LOCK, null);
			String desfecho = resultado.ok() ? "enviada" : resultado.incerto() ? "incerta" : "falhou";
			envios.concluir(id, desfecho, resultado.ok() ? resultado.waMsgId() : null);
			return desfecho;
		}
		catch (EnvioNaConversa.Recusa recusa) {
			log.warn("Agenda: mensagem ao contato não enviada ({}, conversa {})", recusa.codigo(), conversaId);
			envios.concluir(id, "falhou", null);
			return "falhou";
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao enviar a mensagem ao contato (conversa {}, {})", conversaId, falha.getClass().getSimpleName());
			envios.concluir(id, "incerta", null);
			return "incerta";
		}
	}
}
