package br.com.confirmia.assistente.atendimento.agenda;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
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
	private final br.com.confirmia.assistente.atendimento.RecadoNoCanal recadoNoCanal;
	private final AvisosDaAgenda avisos;
	private final AvisosAoDono dono;

	AvisoAoGrupoDaAgenda(EnviosDaAgenda envios, ConfigDoAtendimento configs, NumerosDoAgendador numeros, LocksDeConversa locks, TravasDeEnvio travas,
			AvisosDaAgenda avisos, AvisosAoDono dono, br.com.confirmia.assistente.atendimento.RecadoNoCanal recadoNoCanal) {
		this.envios = envios;
		this.configs = configs;
		this.numeros = numeros;
		this.locks = locks;
		this.recadoNoCanal = recadoNoCanal;
		this.travas = travas;
		this.avisos = avisos;
		this.dono = dono;
	}

	/**
	 * O aviso do evento com o liga/desliga da agenda (AG7, DG7.8): desligado, a reserva fica {@code pulada} e nada sai; ligado, vai ao grupo e, por reserva própria, aos telefones do dono (DG7.10).
	 * {@code chave} é um tipo de {@link AvisosDaAgenda#TIPOS}.
	 */
	String avisarSe(String chave, long eventoId, long numeroId, String texto) {
		if (!avisos.ligado(chave)) {
			envios.reservar(eventoId, numeroId, EnviosDaAgenda.AVISO_DA_EQUIPE).ifPresent(id -> envios.concluir(id, "pulada", null));
			return MensagemAoContatoDaAgenda.PULADA;
		}
		String desfecho = avisar(eventoId, numeroId, texto);
		// O dono não depende do grupo (sem grupo ou número parado ele recebe do mesmo jeito), com reserva própria
		dono.avisarEvento(eventoId, texto);
		return desfecho;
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
		var resultado = enviarAoGrupo(numeroId, grupo, texto);
		envios.concluir(id, resultado.desfecho(), resultado.waMsgId());
		return resultado.desfecho();
	}

	/** O grupo interno do número, ou {@code null}. */
	@Nullable
	String grupoDe(long numeroId) {
		String grupo = configs.config(numeroId).grupoInternoJid();
		return grupo == null || grupo.isEmpty() ? null : grupo;
	}

	/** O número tem grupo interno e está de pé (o aviso do dia só reserva o dia se vai poder sair)? */
	boolean podeAvisar(long numeroId) {
		String grupo = configs.config(numeroId).grupoInternoJid();
		return grupo != null && !grupo.isEmpty() && !numeros.parado(numeroId);
	}

	/** O aviso do dia (AG5, DG5.8): quem chama já reservou o dia em {@code agenda_aviso_do_dia}. O desfecho: {@code enviada}, {@code falhou}, {@code incerta} ou {@link #SEM_GRUPO}. */
	String avisarODia(long numeroId, String texto) {
		String grupo = configs.config(numeroId).grupoInternoJid();
		if (grupo == null || grupo.isEmpty() || numeros.parado(numeroId)) {
			return SEM_GRUPO;
		}
		return enviarAoGrupo(numeroId, grupo, texto).desfecho();
	}

	/** O desfecho do envio ao grupo e, se saiu, o {@code wa_msg_id} (guardado na reserva do aviso). */
	private record Resultado(String desfecho, @Nullable String waMsgId) {
	}

	private Resultado enviarAoGrupo(long numeroId, String grupo, String texto) {
		try {
			CanalDoNumero canal = numeros.canal(numeroId);
			if (canal == null) {
				return new Resultado("falhou", null);
			}
			Envio envio = locks.comLock(numeroId, grupo, () -> travas.comTrava(grupo, numeroId, texto, () -> {
				recadoNoCanal.falamos(numeroId, grupo);
				return enviarAoGrupo(canal, grupo, texto);
			}));
			return new Resultado(envio.ok() ? "enviada" : envio.incerto() ? "incerta" : "falhou", envio.ok() ? envio.waMsgId() : null);
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao avisar a equipe (número {}, {})", numeroId, falha.getClass().getSimpleName());
			return new Resultado("incerta", null);
		}
	}

	/** O aviso ao grupo não tem conversa: {@code conversa_id} nulo em {@code mensagem_enviada}, como no {@code Transferencias#avisar}. */
	@SuppressWarnings("NullAway") // o contrato do canal aceita conversa nula (grupo interno sem linha em conversa)
	private static Envio enviarAoGrupo(CanalDoNumero canal, String grupo, String texto) {
		return canal.enviarTexto(grupo, texto, null);
	}
}
