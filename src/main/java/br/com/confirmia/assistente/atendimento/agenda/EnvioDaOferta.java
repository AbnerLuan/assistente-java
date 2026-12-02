package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.Oferta;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.Envio;

/**
 * A mensagem da oferta da lista de espera ao contato (AG6, DG6.4): reserva {@code (entrada, 'oferta_da_espera', início)} em {@code agenda_envio} <b>sob o lock da conversa</b>, relendo que a
 * oferta ainda vale (pendente aberto, número com a agenda, contato elegível), e envia pelo {@link EnvioNaConversa}, que grava a {@code mensagem_enviada} antes de soltar o lock (garantia 8).
 * Quem não reservou não envia (garantia 6); queda entre o envio e a marca vira {@code incerta} e nunca é reenviada. Se a mensagem não pôde sair, a oferta é desfeita: o pendente nunca segura o
 * horário sem mensagem. O telefone, o jid e o texto não vão a log.
 */
@Component
@NoPerfilAtendimento
class EnvioDaOferta {

	private static final Logger log = LoggerFactory.getLogger(EnvioDaOferta.class);
	private static final Duration ESPERA_DO_LOCK = Duration.ofSeconds(30);

	static final String ENVIADA = "enviada";
	static final String FALHOU = "falhou";
	static final String INCERTA = "incerta";
	/** A mensagem não saiu e a oferta foi desfeita (a oferta deixou de valer, ou a conversa não aceitou o envio). */
	static final String DESFEITA = "desfeita";
	/** Outra volta já reservou esta mensagem: nada a fazer, a oferta é dela. */
	static final String JA_RESERVADA = "ja_reservada";

	/** A reserva não foi feita sob o lock: {@code desfazer} diz se a oferta deixou de valer (desfaz) ou se é de outra volta (deixa). */
	private static final class NaoReservada extends RuntimeException {

		private final boolean desfazer;

		NaoReservada(boolean desfazer) {
			super("reserva não feita", null, false, false);
			this.desfazer = desfazer;
		}
	}

	private final ListaDeEspera espera;
	private final ConsultasDaAgenda consultas;
	private final OperacoesDaAgenda operacoes;
	private final EnvioNaConversa envio;
	private final EstadoDaConversa estado;
	private final ElegibilidadeDoContato contato;
	private final FreiosDaAgenda freios;
	private final PortaoDaAgenda portao;
	private final Clock relogio;

	EnvioDaOferta(ListaDeEspera espera, ConsultasDaAgenda consultas, OperacoesDaAgenda operacoes, EnvioNaConversa envio, EstadoDaConversa estado,
			ElegibilidadeDoContato contato, FreiosDaAgenda freios, PortaoDaAgenda portao, Clock relogio) {
		this.espera = espera;
		this.consultas = consultas;
		this.operacoes = operacoes;
		this.envio = envio;
		this.estado = estado;
		this.contato = contato;
		this.freios = freios;
		this.portao = portao;
		this.relogio = relogio;
	}

	/** O texto da oferta, com o serviço e o horário como estão agora. */
	String texto(Oferta oferta) {
		var visto = consultas.compromisso(oferta.compromissoId());
		String servico = visto.servicoNome() == null ? "horário" : visto.servicoNome();
		return TextosDaEspera.oferta(servico, consultas.textoDoCompromisso(visto.compromisso()));
	}

	/** Envia a oferta; devolve o desfecho. Nunca lança (exceto o cancelamento do desligamento). */
	String enviar(Oferta oferta, long numeroId, String jid) {
		String texto;
		try {
			texto = texto(oferta);
		}
		catch (RuntimeException semTexto) {
			// o horário não pôde ser lido (apagado, erro de leitura): sem mensagem não se segura horário
			log.error("Agenda: texto da oferta da entrada {} não montado; a oferta é desfeita ({})", oferta.esperaId(), semTexto.getClass().getSimpleName());
			espera.desfazerOferta(oferta);
			return DESFEITA;
		}
		var reservaId = new AtomicLong();
		Runnable reservar = () -> {
			if (!aindaVale(oferta, numeroId, jid)) {
				throw new NaoReservada(true);
			}
			var id = espera.reservarEnvio(oferta, numeroId);
			if (id.isEmpty()) {
				throw new NaoReservada(false);
			}
			reservaId.set(id.get());
		};
		java.util.function.Function<String, Long> registrar = waMsgId -> {
			estado.registrarMensagemDaAgenda(new ConversaDoModulo(oferta.conversaId(), numeroId, jid, "", true, "MODULO", EstadoDaConversa.NOME), texto,
					waMsgId,
					"oferta_da_espera");
			operacoes.registrarEnvio(oferta.compromissoId(), OperacoesDaAgenda.OFERTA_DA_ESPERA);
			return 0L;
		};
		Envio resultado;
		try {
			resultado = envio.enviarNaConversa(oferta.conversaId(), texto, registrar, ESPERA_DO_LOCK, reservar);
		}
		catch (NaoReservada naoReservada) {
			if (naoReservada.desfazer) {
				espera.desfazerOferta(oferta);
				return DESFEITA;
			}
			return JA_RESERVADA;
		}
		catch (EnvioNaConversa.Recusa recusa) {
			// nada foi reservado nem enviado: a oferta não fica segurando o horário
			log.info("Agenda: oferta da entrada {} não enviada ({})", oferta.esperaId(), recusa.codigo());
			espera.desfazerOferta(oferta);
			return DESFEITA;
		}
		catch (CancellationException interrompida) {
			// o desligamento no meio do envio: pode ter saído, então a reserva vira incerta antes de subir a interrupção
			if (reservaId.get() != 0) {
				fechar(reservaId.get(), numeroId, INCERTA, null);
			}
			throw interrompida;
		}
		catch (RuntimeException erro) {
			if (reservaId.get() == 0) {
				log.error("Agenda: falha ao enviar a oferta da entrada {} antes da reserva ({})", oferta.esperaId(), erro.getClass().getSimpleName());
				espera.desfazerOferta(oferta);
				return DESFEITA;
			}
			// depois da reserva não se sabe se saiu: incerta (nunca reenviada), a oferta fica
			log.error("Agenda: falha ao enviar a oferta da entrada {} depois da reserva; fica incerta ({})", oferta.esperaId(),
					erro.getClass().getSimpleName());
			fechar(reservaId.get(), numeroId, INCERTA, null);
			return INCERTA;
		}
		String desfecho = resultado.ok() ? ENVIADA : resultado.incerto() ? INCERTA : FALHOU;
		fechar(reservaId.get(), numeroId, desfecho, resultado.ok() ? resultado.waMsgId() : null);
		if (FALHOU.equals(desfecho)) {
			// não saiu: o horário não fica preso a uma mensagem que a pessoa nunca recebeu
			espera.desfazerOferta(oferta);
		}
		return desfecho;
	}

	private void fechar(long reservaId, long numeroId, String desfecho, @Nullable String waMsgId) {
		try {
			espera.concluirEnvio(reservaId, desfecho, waMsgId);
		}
		finally {
			// a vez foi reivindicada pelo laço; o desfecho do POST marca o próximo envio do número (e a pausa por falhas), como nos laços da AG5
			freios.depoisDoEnvio(numeroId, ENVIADA.equals(desfecho), relogio.instant());
		}
	}

	/** Sob o lock da conversa, antes do POST: a oferta ainda vale para esta mensagem? */
	private boolean aindaVale(Oferta oferta, long numeroId, String jid) {
		if (portao.valeParaNumero(numeroId).isEmpty()) {
			return false;
		}
		if (espera.ofertaAberta(oferta.conversaId(), oferta.servicoId(), oferta.inicio()).isEmpty()) {
			return false;
		}
		return contato.motivoDaConversa(numeroId, oferta.conversaId(), jid).isEmpty();
	}
}
