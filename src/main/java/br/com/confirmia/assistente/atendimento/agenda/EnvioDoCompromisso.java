package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.DadosIniciaisDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.Envio;

/**
 * Uma confirmação ou um lembrete a um compromisso (AG5, DG5.1 e DG5.6): descarta o que não vale (bloqueado, ignorado da IA, "sem interesse", sem telefone), acha ou cria a conversa
 * (DG5.7), reserva {@code (compromisso, tipo, início)} em {@code agenda_envio} <b>sob o lock da conversa</b> relendo tudo (compromisso na mesma situação e horário, agenda e portão
 * ligados, contato ainda elegível) e envia pelo {@link EnvioNaConversa}, que grava a {@code mensagem_enviada} antes de soltar o lock (garantia 8). Quem não reservou não envia (garantia
 * 6); queda entre o envio e a marca vira {@code incerta} e nunca é reenviada. Só texto, nunca IA nem mídia. O telefone, o jid e o texto não vão a log.
 */
@Component
@NoPerfilAtendimento
class EnvioDoCompromisso {

	private static final Logger log = LoggerFactory.getLogger(EnvioDoCompromisso.class);
	private static final Duration ESPERA_DO_LOCK = Duration.ofSeconds(30);

	static final String AGENDA_DESLIGADA = "agenda_desligada";
	static final String DESATIVADA = "desativada";
	static final String SITUACAO_MUDOU = "situacao_mudou";
	static final String HORARIO_MUDOU = "horario_mudou";
	static final String REMOVIDO = "removido";
	static final String FORA_DA_AGENDA = "fora_da_agenda";
	/** O que sob o lock é só "agora não": nada é gravado como pulada (CAG5.4): a confirmação ainda sai se a agenda, o portão ou o número voltarem no mesmo dia. */
	private static final Set<String> SEM_PULAR = Set.of(AGENDA_DESLIGADA, DESATIVADA, FORA_DA_AGENDA);

	/** O que a volta sabe do cliente: a agenda, o fuso e os números dela. */
	record Contexto(Agenda agenda, ZoneId fuso, List<Long> numeros) {
	}

	/** A reserva não foi feita (outro fio chegou antes, ou o compromisso deixou de valer sob o lock): nada é enviado. */
	private static final class NaoReservada extends RuntimeException {

		NaoReservada() {
			super("reserva não feita", null, false, false);
		}
	}

	private final ConsultasDaAgenda consultas;
	private final EnviosDaAgenda envios;
	private final OperacoesDaAgenda operacoes;
	private final EnvioNaConversa envio;
	private final EstadoDaConversa estado;
	private final ConversaParaOEnvio conversas;
	private final ElegibilidadeDoContato contato;
	private final FreiosDaAgenda freios;
	private final PortaoDaAgenda portao;
	private final DadosIniciaisDaAgenda dados;
	private final Clock relogio;

	EnvioDoCompromisso(ConsultasDaAgenda consultas, EnviosDaAgenda envios, OperacoesDaAgenda operacoes, EnvioNaConversa envio, EstadoDaConversa estado,
			ConversaParaOEnvio conversas, ElegibilidadeDoContato contato, FreiosDaAgenda freios, PortaoDaAgenda portao, DadosIniciaisDaAgenda dados,
			Clock relogio) {
		this.consultas = consultas;
		this.envios = envios;
		this.operacoes = operacoes;
		this.envio = envio;
		this.estado = estado;
		this.conversas = conversas;
		this.contato = contato;
		this.freios = freios;
		this.portao = portao;
		this.dados = dados;
		this.relogio = relogio;
	}

	/** Registra a mensagem do compromisso como pulada, com o motivo em código; o log leva só ids. */
	void pular(Compromisso c, long numeroId, String tipo, String motivo) {
		pular(c, numeroId, tipo, motivo, relogio.instant());
	}

	/** O mesmo, valendo em {@code quando} (o fechamento da janela da véspera que o laço não fez: o pulo e o aviso dele são do dia da véspera). */
	void pular(Compromisso c, long numeroId, String tipo, String motivo, java.time.Instant quando) {
		if (envios.registrarPulado(c.id(), numeroId, tipo, c.inicio(), motivo, quando)) {
			log.info("Agenda: {} do compromisso {} pulada ({})", tipo, c.id(), motivo);
		}
	}

	/** Só para os testes: true se a tentativa consumiu a vez do número ({@link #tentarComVez} diferente de {@link Vez#NENHUMA}). */
	boolean tentar(Compromisso c, String tipo, long numeroDaVolta, Contexto ctx) {
		return tentarComVez(c, tipo, numeroDaVolta, ctx) != Vez.NENHUMA;
	}

	/**
	 * O que a tentativa fez com a vez do número: nada, gastou sem enviar (número fora do ar, Evolution fora) ou foi ao POST ({@code ENVIOU}: reservou e tentou enviar, com qualquer desfecho, inclusive
	 * {@code falhou} e {@code incerta}, que também contam no ritmo do número).
	 */
	enum Vez {
		NENHUMA, GASTA, ENVIOU
	}

	/**
	 * Tenta o compromisso sem nunca deixar uma exceção de antes da reserva (compromisso apagado, erro de leitura) travar os seguintes da volta: ela é registrada só com a classe e a tentativa vale
	 * como nada feito. Depois da reserva as falhas já são tratadas dentro do envio (incerta, nunca reenviada).
	 */
	Vez tentarComVez(Compromisso c, String tipo, long numeroDaVolta, Contexto ctx) {
		try {
			return tentarSemProteger(c, tipo, numeroDaVolta, ctx);
		}
		catch (CancellationException interrompida) {
			throw interrompida;
		}
		catch (RuntimeException erro) {
			log.error("Agenda: falha ao tentar {} do compromisso {} ({})", tipo, c.id(), erro.getClass().getSimpleName());
			return Vez.NENHUMA;
		}
	}

	private Vez tentarSemProteger(Compromisso c, String tipo, long numeroDaVolta, Contexto ctx) {
		var resolvido = conversas.resolver(c, ctx.numeros());
		var alvo = resolvido.alvo();
		if (alvo == null) {
			pular(c, numeroDaVolta, tipo, motivoOu(resolvido.motivo()));
			return Vez.NENHUMA;
		}
		if (alvo.numeroId() != numeroDaVolta) {
			// O dono do compromisso é outro número: a volta dele é que envia (nunca dois números pelo mesmo compromisso)
			return Vez.NENHUMA;
		}
		Optional<String> impedido = alvo.conversaId() != null && alvo.jid() != null ? contato.motivoDaConversa(alvo.numeroId(), alvo.conversaId(), alvo.jid())
				: contato.motivoDoContato(alvo.numeroId(), motivoOu(alvo.telefone()));
		if (impedido.isPresent()) {
			pular(c, alvo.numeroId(), tipo, impedido.get());
			return Vez.NENHUMA;
		}
		var garantida = conversas.garantirConversa(alvo, c);
		var com = garantida.alvo();
		if (com == null || com.conversaId() == null || com.jid() == null) {
			String motivo = motivoOu(garantida.motivo());
			if (ConversaParaOEnvio.EVOLUTION_FORA.equals(motivo)) {
				// Nada foi reservado: a próxima volta tenta de novo; a falha conta no ritmo do número
				freios.depoisDoEnvio(alvo.numeroId(), false, relogio.instant());
				return Vez.GASTA;
			}
			pular(c, alvo.numeroId(), tipo, motivo);
			return Vez.NENHUMA;
		}
		return enviar(c, tipo, com.numeroId(), com.conversaId(), com.jid(), ctx);
	}

	private Vez enviar(Compromisso c, String tipo, long numeroId, long conversaId, String jid, Contexto ctx) {
		String texto = texto(c, tipo, ctx);
		var reservaId = new AtomicLong();
		Runnable reservar = () -> {
			String motivo = conferirSobOLock(c, tipo, numeroId, conversaId, jid);
			if (motivo != null) {
				if (!SEM_PULAR.contains(motivo)) {
					pular(c, numeroId, tipo, motivo);
				}
				throw new NaoReservada();
			}
			var id = envios.reservarDoCompromisso(c.id(), numeroId, tipo, c.inicio());
			if (id.isEmpty()) {
				throw new NaoReservada();
			}
			reservaId.set(id.get());
		};
		String eventoDoSistema = EnviosDaAgenda.CONFIRMACAO.equals(tipo) ? OperacoesDaAgenda.CONFIRMACAO_PEDIDA : OperacoesDaAgenda.LEMBRETE_ENVIADO;
		Function<String, Long> registrar = waMsgId -> {
			try {
				estado.registrarMensagemDaAgenda(new ConversaDoModulo(conversaId, numeroId, jid, "", true, "MODULO", EstadoDaConversa.NOME), texto, waMsgId,
						tipo);
			}
			catch (RuntimeException falha) {
				// A mensagem já saiu: o evento "confirmação pedida" é gravado mesmo sem o registro na conversa (o eco dela está coberto por mensagem_enviada)
				log.error("Agenda: {} do compromisso {} enviada, mas não registrada na conversa ({})", tipo, c.id(), falha.getClass().getSimpleName());
			}
			operacoes.registrarEnvio(c.id(), eventoDoSistema);
			return 0L;
		};
		Envio resultado;
		try {
			resultado = envio.enviarNaConversa(conversaId, texto, registrar, ESPERA_DO_LOCK, reservar);
		}
		catch (NaoReservada naoReservada) {
			return Vez.NENHUMA;
		}
		catch (EnvioNaConversa.Recusa recusa) {
			// Nada foi reservado nem enviado. Conversa ocupada: tenta de novo na próxima volta. Número indisponível: encerra a volta. O resto (conversa não autorizada...) não muda sozinho: pulada, com o motivo
			log.info("Agenda: {} do compromisso {} não enviada ({})", tipo, c.id(), recusa.codigo());
			if ("conversa_ocupada".equals(recusa.codigo())) {
				return Vez.NENHUMA;
			}
			if ("numero_indisponivel".equals(recusa.codigo())) {
				return Vez.GASTA;
			}
			pular(c, numeroId, tipo, recusa.codigo());
			return Vez.NENHUMA;
		}
		catch (CancellationException interrompida) {
			// O desligamento no meio do envio: pode ter saído, então a reserva vira incerta antes de subir a interrupção
			if (reservaId.get() != 0) {
				fechar(reservaId.get(), numeroId, "incerta", null);
			}
			throw interrompida;
		}
		catch (RuntimeException erro) {
			if (reservaId.get() == 0) {
				throw erro;
			}
			// Depois da reserva não se sabe se saiu: incerta (nunca reenviada), conta no ritmo do número
			log.error("Agenda: falha no envio {} do compromisso {} depois da reserva; fica incerta ({})", tipo, c.id(), erro.getClass().getSimpleName());
			fechar(reservaId.get(), numeroId, "incerta", null);
			return Vez.ENVIOU;
		}
		try {
			fechar(reservaId.get(), numeroId, resultado.ok() ? "enviada" : resultado.incerto() ? "incerta" : "falhou",
					resultado.ok() ? resultado.waMsgId() : null);
		}
		catch (RuntimeException erro) {
			// Já foi ao POST: a reserva fica "reservada" (a subida a marca incerta) e a volta não segue para outro compromisso
			log.error("Agenda: falha ao fechar o envio {} do compromisso {} ({})", tipo, c.id(), erro.getClass().getSimpleName());
		}
		return Vez.ENVIOU;
	}

	private void fechar(long reservaId, long numeroId, String desfecho, @Nullable String waMsgId) {
		try {
			envios.concluirDoCompromisso(reservaId, desfecho, waMsgId, null);
		}
		finally {
			// O espaçamento e a pausa por falhas valem mesmo se o banco falhou ao fechar a reserva
			freios.depoisDoEnvio(numeroId, "enviada".equals(desfecho), relogio.instant());
		}
	}

	/** Sob o lock da conversa, antes do POST: o compromisso ainda vale para esta mensagem? O motivo se não vale, nulo se vale. */
	private @Nullable String conferirSobOLock(Compromisso c, String tipo, long numeroId, long conversaId, String jid) {
		if (portao.valeParaNumero(numeroId).isEmpty()) {
			return AGENDA_DESLIGADA;
		}
		Agenda agenda = consultas.agenda();
		if (!agenda.ativa()) {
			return AGENDA_DESLIGADA;
		}
		if (!consultas.numerosDaAgenda(agenda.idGravado()).contains(numeroId)) {
			return FORA_DA_AGENDA;
		}
		boolean confirmacao = EnviosDaAgenda.CONFIRMACAO.equals(tipo);
		if (confirmacao ? !agenda.confirmacaoAtiva() : agenda.lembreteMinAntes() == null) {
			return DESATIVADA;
		}
		CompromissoVisto atual;
		try {
			atual = consultas.compromisso(c.id());
		}
		catch (ErroDaAgenda naoAchou) {
			return REMOVIDO;
		}
		Compromisso agora = atual.compromisso();
		if (!agora.inicio().equals(c.inicio())) {
			return HORARIO_MUDOU;
		}
		boolean serve = confirmacao ? agora.situacao() == Situacao.MARCADO : agora.situacao() == Situacao.MARCADO || agora.situacao() == Situacao.CONFIRMADO;
		if (!serve) {
			return SITUACAO_MUDOU;
		}
		return contato.motivoDaConversa(numeroId, conversaId, jid).orElse(null);
	}

	private static String motivoOu(@Nullable String valor) {
		return Objects.requireNonNullElse(valor, "sem_motivo");
	}

	private String texto(Compromisso c, String tipo, Contexto ctx) {
		CompromissoVisto visto = consultas.compromisso(c.id());
		boolean confirmacao = EnviosDaAgenda.CONFIRMACAO.equals(tipo);
		var valores = new TextosDaAgenda.Valores(TextosDaAgenda.primeiroNome(c.contatoNome()), visto.servicoNome(),
				confirmacao ? TextosDaAgenda.diaDaConfirmacao(c.inicio(), ctx.fuso()) : TextosDaAgenda.diaDoLembrete(c.inicio(), relogio.instant(), ctx.fuso()),
				TextosDaAgenda.horaDe(c.inicio(), ctx.fuso()),
				consultas.profissionalParaOTexto(c), dados.nomeDoNegocio());
		return confirmacao ? TextosDaAgenda.confirmacao(ctx.agenda().textoConfirmacao(), valores)
				: TextosDaAgenda.lembrete(ctx.agenda().textoLembrete(), valores);
	}
}
