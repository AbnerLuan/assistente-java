package br.com.confirmia.assistente.atendimento.agenda;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Envio;

/**
 * O aviso da agenda à equipe (AG4, DG4.16) no grupo interno do número, pelo caminho do {@code Transferencias#avisar}: lock {@code (número, grupo)}, trava de envio, e a
 * {@code mensagem_enviada} do canal com {@code conversa_id} nulo; nunca dois locks de conversa ao mesmo tempo. Reserva {@code (evento, aviso_da_equipe)} antes (no máximo um aviso por
 * evento). Sem grupo configurado, nada. O texto só leva serviço, horário e o nome dado ao marcar; nunca fala do contato nem de observação, e não vai a log.
 */
@Component
@NoPerfilAtendimento
class AvisoAoGrupoDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(AvisoAoGrupoDaAgenda.class);
	static final String SEM_GRUPO = "sem_grupo";

	private final EnviosDaAgenda envios;
	private final ConfigDoAtendimento configs;
	private final NumerosDoAgendador numeros;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;

	AvisoAoGrupoDaAgenda(EnviosDaAgenda envios, ConfigDoAtendimento configs, NumerosDoAgendador numeros, LocksDeConversa locks, TravasDeEnvio travas) {
		this.envios = envios;
		this.configs = configs;
		this.numeros = numeros;
		this.locks = locks;
		this.travas = travas;
	}

	/** O desfecho: {@code enviada}, {@code falhou}, {@code incerta}, {@code pulada} (já reservado) ou {@link #SEM_GRUPO}. */
	String avisar(long eventoId, long numeroId, String texto) {
		return avisar(eventoId, numeroId, EnviosDaAgenda.AVISO_DA_EQUIPE, texto);
	}

	/** O mesmo, com o tipo da reserva: o aviso de limite do dia não pode colidir com o aviso do evento. */
	String avisar(long eventoId, long numeroId, String tipo, String texto) {
		String grupo = configs.config(numeroId).grupoInternoJid();
		if (grupo == null || grupo.isEmpty()) {
			return SEM_GRUPO;
		}
		if (numeros.parado(numeroId)) {
			return SEM_GRUPO;
		}
		var reserva = envios.reservar(eventoId, numeroId, tipo);
		if (reserva.isEmpty()) {
			return MensagemAoContatoDaAgenda.PULADA;
		}
		long id = reserva.get();
		try {
			CanalDoNumero canal = numeros.canal(numeroId);
			if (canal == null) {
				envios.concluir(id, "falhou", null);
				return "falhou";
			}
			Envio envio = locks.comLock(numeroId, grupo, () -> travas.comTrava(grupo, numeroId, texto, () -> enviarAoGrupo(canal, grupo, texto)));
			String desfecho = envio.ok() ? "enviada" : envio.incerto() ? "incerta" : "falhou";
			envios.concluir(id, desfecho, envio.ok() ? envio.waMsgId() : null);
			return desfecho;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao avisar a equipe (número {}, {})", numeroId, falha.getClass().getSimpleName());
			envios.concluir(id, "incerta", null);
			return "incerta";
		}
	}

	/** O aviso ao grupo não tem conversa: {@code conversa_id} nulo em {@code mensagem_enviada}, como no {@code Transferencias#avisar}. */
	@SuppressWarnings("NullAway") // o contrato do canal aceita conversa nula (grupo interno sem linha em conversa)
	private static Envio enviarAoGrupo(CanalDoNumero canal, String grupo, String texto) {
		return canal.enviarTexto(grupo, texto, null);
	}
}
