package br.com.confirmia.assistente.numeros.banco;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** modulos.numero_criado: só o módulo atendimento tem gancho (garantir_config). Falha só vira log. */
@Component
public class GanchoNumeroCriado {

	private static final Logger log = LoggerFactory.getLogger(GanchoNumeroCriado.class);
	static final String MENSAGEM_TRANSFERENCIA_PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";

	private final JdbcClient jdbc;
	private final Clock relogio;

	public GanchoNumeroCriado(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public void numeroCriado(long numeroId, boolean atendimento) {
		if (!atendimento) {
			return;
		}
		try {
			jdbc.sql("INSERT INTO atendimento_config (numero_id, atualizado_em, mensagem_transferencia) "
					+ "VALUES (?, ?, ?) ON CONFLICT(numero_id) DO NOTHING")
					.param(numeroId).param(RepositorioDeNumeros.agora(relogio))
					.param(MENSAGEM_TRANSFERENCIA_PADRAO).update();
		} catch (RuntimeException e) {
			log.error("Módulo atendimento: falha no gancho de número criado ({})", numeroId, e);
		}
	}
}
