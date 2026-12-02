package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agenda.AvisosDaAgenda.Telefone;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Envio;

/**
 * Os avisos da agenda no WhatsApp do dono (AG7, DG7.10): o resumo e os avisos ligados vão, no privado, aos até três telefones cadastrados, pelo número de menor id da agenda que está de pé, sob o lock
 * {@code (número, jid do telefone)} e a trava de envio, sem criar conversa ({@code conversa_id} nulo em {@code mensagem_enviada}). Respeitam a janela de 08:00 às 20:00 e não contam no teto de mensagens
 * ativas. Nunca lançam; o telefone não vai a log.
 */
@Component
@NoPerfilAtendimento
class AvisosAoDono {

	private static final Logger log = LoggerFactory.getLogger(AvisosAoDono.class);

	private final AvisosDaAgenda avisos;
	private final ConsultasDaAgenda consultas;
	private final NumerosDoAgendador numeros;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final FreiosDaAgenda freios;
	private final Clock relogio;

	AvisosAoDono(AvisosDaAgenda avisos, ConsultasDaAgenda consultas, NumerosDoAgendador numeros, LocksDeConversa locks, TravasDeEnvio travas, FreiosDaAgenda freios,
			Clock relogio) {
		this.avisos = avisos;
		this.consultas = consultas;
		this.numeros = numeros;
		this.locks = locks;
		this.travas = travas;
		this.freios = freios;
		this.relogio = relogio;
	}

	/** Os telefones cadastrados. */
	List<Telefone> telefones() {
		return avisos.telefones();
	}

	/** O número de menor id da agenda que está de pé, ou -1. */
	long numeroDeEnvio() {
		long agendaId = consultas.agenda().idGravado();
		return consultas.numerosDaAgenda(agendaId).stream().sorted().filter(n -> !numeros.parado(n)).findFirst().orElse(-1L);
	}

	/** A hora de hoje cabe na janela do aviso ativo (08:00 às 20:00 no fuso da agenda)? */
	boolean dentroDaJanela() {
		return freios.dentroDaJanela(relogio.instant(), ZoneId.of(consultas.agenda().fuso()));
	}

	/** Avisa todos os telefones (os avisos do evento: sem reserva por dia). Nunca lança. */
	void avisar(long numeroDoEvento, String texto) {
		try {
			if (!dentroDaJanela()) {
				return;
			}
			long numero = numeroDeEnvio();
			if (numero < 0) {
				return;
			}
			for (Telefone t : telefones()) {
				enviarA(numero, t, texto);
			}
		}
		catch (java.util.concurrent.CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao avisar o dono ({})", falha.getClass().getSimpleName());
		}
	}

	/** Um telefone; devolve se saiu. */
	boolean enviarA(long numeroId, Telefone telefone, String texto) {
		try {
			CanalDoNumero canal = numeros.canal(numeroId);
			if (canal == null) {
				return false;
			}
			String jid = telefone.telefone() + "@s.whatsapp.net";
			Envio envio = locks.comLock(numeroId, jid, () -> travas.comTrava(jid, numeroId, texto, () -> enviar(canal, jid, texto)));
			return envio.ok();
		}
		catch (java.util.concurrent.CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao avisar o telefone {} do dono ({})", telefone.id(), falha.getClass().getSimpleName());
			return false;
		}
	}

	@SuppressWarnings("NullAway") // o contrato do canal aceita conversa nula (aviso ao dono não abre conversa)
	private static Envio enviar(CanalDoNumero canal, String jid, String texto) {
		return canal.enviarTexto(jid, texto, null);
	}
}
