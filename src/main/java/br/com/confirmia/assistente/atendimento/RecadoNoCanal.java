package br.com.confirmia.assistente.atendimento;

import java.time.Duration;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O que quem envia ao canal da equipe precisa dizer ao recado da agenda (spec AGD, DAGD.9 e DAGD.11). O "sim" solto só confirma quando a proposta é a nossa última mensagem no canal: toda outra
 * mensagem nossa ao grupo ou ao telefone avisa aqui, dentro da trava de envio e antes do POST. A marca fica no banco: depois de um reinício, ou de um envio sem desfecho, exige-se a citação.
 */
@Component
@NoPerfilAtendimento
public class RecadoNoCanal {

	/** Passado este tempo da confirmação, o que não saiu não sai mais. */
	public static final Duration PRAZO_DO_ENVIO = Duration.ofMinutes(60);

	private final JdbcClient jdbc;

	RecadoNoCanal(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void falamos(long numeroId, String jid) {
		jdbc.sql("UPDATE agenda_recado SET sim_solto = false WHERE sim_solto AND numero_id = ? AND " + ContatosIgnorados.chaveSql("canal_jid") + " = "
				+ ContatosIgnorados.chaveSql("?::text")).params(numeroId, jid).update();
	}
}
