package br.com.confirmia.assistente.atendimento;

import java.time.Duration;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O "sim" solto só confirma um recado da agenda quando a proposta é a nossa última mensagem no canal (spec AGD, DAGD.9). Todo envio passa pela trava de {@link TravasDeEnvio} (painel, IA, avisos,
 * realertas, envio em massa, o próprio agente), e é ali, antes do POST, que a marca sai. A marca fica no banco: depois de um reinício, ou de um envio sem desfecho, exige-se a citação.
 */
@Component
@NoPerfilAtendimento
public class RecadoNoCanal {

	/** Passado este tempo da confirmação, o que não saiu não sai mais. */
	public static final Duration PRAZO_DO_ENVIO = Duration.ofMinutes(60);

	private final JdbcClient jdbc;

	RecadoNoCanal(JdbcClient jdbc, TravasDeEnvio travas) {
		this.jdbc = jdbc;
		travas.antesDeCadaEnvio(this::falamos);
	}

	private void falamos(long numeroId, String jid) {
		jdbc.sql("UPDATE agenda_recado SET sim_solto = false WHERE sim_solto AND estado = 'aberta' AND numero_id = ? AND "
				+ ContatosIgnorados.chaveSql("canal_jid") + " = "
				+ ContatosIgnorados.chaveSql("?::text")).params(numeroId, jid).update();
	}
}
