package br.com.confirmia.assistente.base.equipe.suporte;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os alertas à equipe já enviados (spec Suporte, S4, D11): {@code equipe.alerta_da_equipe}, uma linha por (cliente, tipo, dia), só na camada da equipe e só {@code SELECT} e
 * {@code INSERT}. A linha é gravada <b>depois</b> que o e-mail saiu: sem ela a próxima volta tenta de novo (a {@code Idempotency-Key} do e-mail evita o envio dobrado). Só
 * ids, tipo e datas.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = {"assistente.suporte.ativo", "assistente.suporte.alertas.ativo"}, havingValue = "true")
public class AlertasRegistrados {

	private final JdbcClient jdbc;
	private final Clock relogio;

	AlertasRegistrados(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Já se avisou esta condição neste dia? */
	public boolean jaAvisado(long clienteId, String tipo, LocalDate dia) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("SELECT EXISTS (SELECT 1 FROM equipe.alerta_da_equipe WHERE cliente_id = ? AND tipo = ? AND dia = ?)")
						.params(clienteId, tipo, dia).query(Boolean.class).single());
	}

	/** Grava que a condição foi avisada no dia; se a linha já existe, não faz nada. */
	public void registrar(long clienteId, String tipo, LocalDate dia) {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc
				.sql("INSERT INTO equipe.alerta_da_equipe (cliente_id, tipo, dia, enviado_em) VALUES (?, ?, ?, ?) ON CONFLICT (cliente_id, tipo, dia) DO NOTHING")
				.params(clienteId, tipo, dia, OffsetDateTime.now(relogio)).update());
	}
}
