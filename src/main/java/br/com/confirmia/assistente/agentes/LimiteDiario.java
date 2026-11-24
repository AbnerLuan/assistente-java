package br.com.confirmia.assistente.agentes;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.banco.SqlPortavel;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.ConversaDaMensagem;

/** O limite diário de custo (agentes.limite_atingido, agentes.py:798-821). O aviso vai uma vez por dia. */
@Component
class LimiteDiario {

	static final String AVISO_LIMITE = "Limite diário de uso atingido. Volto a responder amanhã.";

	private static final Logger log = LoggerFactory.getLogger(LimiteDiario.class);

	private final JdbcClient jdbc;
	private final Clock relogio;

	LimiteDiario(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Se a conversa tem limite e o gasto de hoje já chegou nele. */
	boolean atingido(ConversaDaMensagem conversa, CanalDoNumero canal) {
		long id = conversa.id();
		String jid = conversa.jid();
		Double limite = conversa.limiteDiarioUsd();
		if (limite == null) {
			return false;
		}
		String hoje = LocalDate.now(relogio).toString();
		double gasto = jdbc.sql("SELECT " + SqlPortavel.somaReal("custo_usd") + " FROM uso WHERE conversa_id = ? AND criado_em >= ?")
				.param(id).param(hoje).query(Double.class).single();
		if (gasto < limite) {
			return false;
		}
		// Grava o dia do aviso se ainda não foi dado nesse dia: só o primeiro avisa, mesmo com mensagens simultâneas
		boolean primeiro = jdbc.sql("UPDATE conversa SET limite_avisado_em = ? WHERE id = ? AND limite_avisado_em IS DISTINCT FROM ?")
				.param(hoje).param(id).param(hoje).update() > 0;
		if (!primeiro) {
			log.info("Limite diário de {} atingido (US$ {} de {}): mensagem ignorada", jid, quatroCasas(gasto), quatroCasas(limite));
			return true;
		}
		log.info("Limite diário de {} atingido (US$ {} de {}): avisando", jid, quatroCasas(gasto), quatroCasas(limite));
		if (!canal.enviarTexto(jid, AVISO_LIMITE, id).ok()) {
			// Não chegou: a próxima mensagem tenta avisar de novo
			jdbc.sql("UPDATE conversa SET limite_avisado_em = ? WHERE id = ?").param(conversa.limiteAvisadoEm()).param(id).update();
		}
		return true;
	}

	private static String quatroCasas(double valor) {
		return String.format(Locale.ROOT, "%.4f", valor);
	}
}
