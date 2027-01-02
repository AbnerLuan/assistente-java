package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O "sim" solto só confirma um recado da agenda quando a proposta é a nossa última mensagem no canal (spec AGD, DAGD.9). Todo envio passa pela trava de {@link TravasDeEnvio} (painel, IA, avisos,
 * realertas, envio em massa, o próprio agente), e é ali, antes do POST, que a marca sai do banco. Falha fechado sem segurar a mensagem de ninguém: se a marca não sai, o canal fica "incerto" em
 * memória; como a memória se perde num reinício, a subida tira a marca de todas as propostas abertas.
 */
@Component
@NoPerfilAtendimento
public class RecadoNoCanal implements SmartInitializingSingleton {

	/** Passado este tempo da confirmação, o que não saiu não sai mais. */
	public static final Duration PRAZO_DO_ENVIO = Duration.ofMinutes(60);
	/** Por quanto tempo uma proposta aceita confirmação; a dúvida sobre o canal não precisa durar mais. */
	public static final Duration VALIDADE_DA_PROPOSTA = Duration.ofMinutes(30);

	private static final Logger log = LoggerFactory.getLogger(RecadoNoCanal.class);

	private record Canal(long numeroId, String chave) {
	}

	private final JdbcClient jdbc;
	private final PercursoDosClientes percurso;
	private final Clock relogio;
	/** Canal incerto até o instante: depois dele, nenhuma proposta que existia na falha ainda vale. */
	private final Map<Canal, Instant> incertos = new ConcurrentHashMap<>();

	RecadoNoCanal(JdbcClient jdbc, TravasDeEnvio travas, PercursoDosClientes percurso, Clock relogio) {
		this.jdbc = jdbc;
		this.percurso = percurso;
		this.relogio = relogio;
		travas.antesDeCadaEnvio(this::falamos);
	}

	/** A subida: o que esta instância sabia se perdeu, então toda proposta aberta passa a exigir a citação. */
	@Override
	public void afterSingletonsInstantiated() {
		percurso.paraCada(Alcance.TODOS, "agenda: propostas de recado na subida",
				cliente -> jdbc.sql("UPDATE agenda_recado SET sim_solto = false WHERE sim_solto AND estado = 'aberta'").update());
	}

	/** Não se sabe se a proposta do canal ainda é a nossa última mensagem. */
	public boolean incerto(long numeroId, String jid) {
		Instant ate = incertos.get(canal(numeroId, jid));
		return ate != null && relogio.instant().isBefore(ate);
	}

	/** Uma proposta nova do canal foi gravada: ela é a última mensagem. */
	public void propostaGravada(long numeroId, String jid) {
		incertos.remove(canal(numeroId, jid));
	}

	/** A mesma forma comparável de {@link ContatosIgnorados#chaveSql}: sem o sufixo de pessoa e com o celular brasileiro sem o nono dígito. */
	private static Canal canal(long numeroId, String jid) {
		return new Canal(numeroId, jid.replaceFirst("@s\\.whatsapp\\.net\\z", "").replaceFirst("^(55[0-9]{2})9([0-9]{8})\\z", "$1$2"));
	}

	private void falamos(long numeroId, String jid) {
		try {
			jdbc.sql("UPDATE agenda_recado SET sim_solto = false WHERE sim_solto AND estado = 'aberta' AND numero_id = ? AND "
					+ ContatosIgnorados.chaveSql("canal_jid") + " = " + ContatosIgnorados.chaveSql("?::text")).params(numeroId, jid).update();
		}
		catch (RuntimeException falha) {
			Instant agora = relogio.instant();
			incertos.values().removeIf(ate -> !agora.isBefore(ate));
			incertos.put(canal(numeroId, jid), agora.plus(VALIDADE_DA_PROPOSTA));
			log.error("Agenda: não deu para marcar o envio no canal do número {} ({}); a confirmação solta fica suspensa nele", numeroId,
					falha.getClass().getSimpleName());
		}
	}
}
