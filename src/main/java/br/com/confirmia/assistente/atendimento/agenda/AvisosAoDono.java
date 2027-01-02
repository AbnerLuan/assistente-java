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
	private final br.com.confirmia.assistente.atendimento.RecadoNoCanal recadoNoCanal;
	private final FreiosDaAgenda freios;
	private final Clock relogio;
	private final org.springframework.jdbc.core.simple.JdbcClient jdbc;

	AvisosAoDono(AvisosDaAgenda avisos, ConsultasDaAgenda consultas, NumerosDoAgendador numeros, LocksDeConversa locks, TravasDeEnvio travas,
			br.com.confirmia.assistente.atendimento.RecadoNoCanal recadoNoCanal,
			FreiosDaAgenda freios,
			Clock relogio, org.springframework.jdbc.core.simple.JdbcClient jdbc) {
		this.jdbc = jdbc;
		this.avisos = avisos;
		this.consultas = consultas;
		this.numeros = numeros;
		this.locks = locks;
		this.recadoNoCanal = recadoNoCanal;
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

	/** A chave estável das reservas do dono: o menor id dos números da agenda, esteja ele de pé ou não (quem envia pode mudar; a reserva não). */
	private long numeroDaReserva() {
		return consultas.numerosDaAgenda(consultas.agenda().idGravado()).stream().mapToLong(Long::longValue).min().orElse(-1L);
	}

	private boolean reservar(long numeroChave, java.time.LocalDate dia, String tipo, String destino) {
		return jdbc.sql("INSERT INTO agenda_aviso_do_dia (numero_id, dia, tipo, enviado_em, destino) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(numeroChave, dia, tipo, java.time.OffsetDateTime.ofInstant(relogio.instant(), java.time.ZoneOffset.UTC), destino).update() > 0;
	}

	/**
	 * O aviso de um evento aos telefones do dono (DG7.10), independente do grupo: uma reserva por (evento, telefone) e os mesmos freios (número de pé, janela de 08:00 às 20:00; fora dela, nada é
	 * reservado nem enviado). Nunca lança.
	 */
	void avisarEvento(long eventoId, String texto) {
		try {
			var telefones = telefones();
			long numero = numeroDeEnvio();
			if (telefones.isEmpty() || numero < 0 || !dentroDaJanela()) {
				return;
			}
			long chave = numeroDaReserva();
			java.time.LocalDate hoje = relogio.instant().atZone(ZoneId.of(consultas.agenda().fuso())).toLocalDate();
			for (Telefone t : telefones) {
				if (reservar(chave, hoje, "aviso_do_dono", "e" + eventoId + "-" + t.id())) {
					enviarA(numero, t, texto);
				}
			}
		}
		catch (java.util.concurrent.CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao avisar o dono ({})", falha.getClass().getSimpleName());
		}
	}

	/** O aviso do dia (resumo, sem confirmação) aos telefones do dono: uma reserva por (dia, tipo, telefone), independente do número que envia. Devolve quantos saíram. */
	int avisarDoDia(java.time.LocalDate dia, String tipo, java.util.function.Supplier<String> texto) {
		long numero = numeroDeEnvio();
		if (numero < 0 || !dentroDaJanela()) {
			return 0;
		}
		long chave = numeroDaReserva();
		int enviados = 0;
		for (Telefone t : telefones()) {
			if (reservar(chave, dia, tipo, String.valueOf(t.id()))) {
				enviarA(numero, t, texto.get());
				enviados++;
			}
		}
		return enviados;
	}

	/** Um telefone; devolve se saiu. */
	boolean enviarA(long numeroId, Telefone telefone, String texto) {
		try {
			CanalDoNumero canal = numeros.canal(numeroId);
			if (canal == null) {
				return false;
			}
			String jid = telefone.telefone() + "@s.whatsapp.net";
			Envio envio = locks.comLock(numeroId, jid, () -> travas.comTrava(jid, numeroId, texto, () -> {
				recadoNoCanal.falamos(numeroId, jid);
				return enviar(canal, jid, texto);
			}));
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
