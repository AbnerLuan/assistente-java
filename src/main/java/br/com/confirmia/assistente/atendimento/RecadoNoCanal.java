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
 * realertas, envio em massa, o próprio agente), e é ali, antes do POST, que a marca sai. Falha fechado: só vale o "sim" solto nos canais que esta instância sabe que estão na proposta. Reinício ou
 * erro ao tirar a marca esquecem o canal, sem segurar mensagem de ninguém, e a confirmação passa a exigir a citação. Sem proposta à espera, um envio não toca em nenhuma tabela da agenda.
 */
@Component
@NoPerfilAtendimento
public class RecadoNoCanal implements SmartInitializingSingleton {

	/** Passado este tempo da confirmação, o que não saiu não sai mais. */
	public static final Duration PRAZO_DO_ENVIO = Duration.ofMinutes(60);
	/** Por quanto tempo uma proposta aceita confirmação. */
	public static final Duration VALIDADE_DA_PROPOSTA = Duration.ofMinutes(30);

	private static final Logger log = LoggerFactory.getLogger(RecadoNoCanal.class);

	private record Canal(long numeroId, String chave) {
	}

	private final JdbcClient jdbc;
	private final PercursoDosClientes percurso;
	private final Clock relogio;
	/** Os canais cuja última mensagem nossa é uma proposta, até quando ela vale. */
	private final Map<Canal, Instant> naProposta = new ConcurrentHashMap<>();

	RecadoNoCanal(JdbcClient jdbc, TravasDeEnvio travas, PercursoDosClientes percurso, Clock relogio) {
		this.jdbc = jdbc;
		this.percurso = percurso;
		this.relogio = relogio;
		travas.antesDeCadaEnvio(this::falamos);
	}

	/** A subida: o que a instância anterior sabia se perdeu, e toda proposta aberta passa a exigir a citação, também no banco. */
	@Override
	public void afterSingletonsInstantiated() {
		naProposta.clear();
		percurso.paraCada(Alcance.TODOS, "agenda: propostas de recado na subida",
				cliente -> jdbc.sql("UPDATE agenda_recado SET sim_solto = false WHERE sim_solto AND estado = 'aberta'").update());
	}

	/** A proposta do canal ainda é a nossa última mensagem? */
	public boolean naProposta(long numeroId, String jid) {
		return naProposta.containsKey(canal(numeroId, jid));
	}

	/** Uma proposta do canal acabou de sair e foi gravada. */
	public void propostaGravada(long numeroId, String jid) {
		Instant agora = relogio.instant();
		naProposta.values().removeIf(ate -> !agora.isBefore(ate));
		naProposta.put(canal(numeroId, jid), agora.plus(VALIDADE_DA_PROPOSTA));
	}

	/** A mesma forma comparável de {@link ContatosIgnorados#chaveSql}: sem o sufixo de pessoa e com o celular brasileiro sem o nono dígito. */
	private static Canal canal(long numeroId, String jid) {
		return new Canal(numeroId, jid.replaceFirst("@s\\.whatsapp\\.net\\z", "").replaceFirst("^(55[0-9]{2})9([0-9]{8})\\z", "$1$2"));
	}

	private void falamos(long numeroId, String jid) {
		// Um {@code @lid} não diz de que telefone é: esquece as propostas do número inteiro
		boolean semTelefone = jid.endsWith("@lid");
		// Esquecido antes do banco: um erro no UPDATE deixa o canal sem o "sim" solto
		boolean havia = semTelefone ? naProposta.keySet().removeIf(c -> c.numeroId() == numeroId) : naProposta.remove(canal(numeroId, jid)) != null;
		if (!havia) {
			return;
		}
		try {
			String doNumero = "UPDATE agenda_recado SET sim_solto = false WHERE sim_solto AND estado = 'aberta' AND numero_id = ?";
			if (semTelefone) {
				jdbc.sql(doNumero).param(numeroId).update();
			}
			else {
				jdbc.sql(doNumero + " AND " + ContatosIgnorados.chaveSql("canal_jid") + " = " + ContatosIgnorados.chaveSql("?::text")).params(numeroId, jid)
						.update();
			}
		}
		catch (RuntimeException falha) {
			log.error("Agenda: não deu para marcar o envio no canal do número {} ({}); a confirmação solta fica suspensa nele", numeroId,
					falha.getClass().getSimpleName());
		}
	}
}
