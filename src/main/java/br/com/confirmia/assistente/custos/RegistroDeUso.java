package br.com.confirmia.assistente.custos;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

/**
 * Uma linha em {@code uso} por chamada à Anthropic (custos.registrar e db.gravar_uso, custos.py:83-93 e db.py:570-594). O custo já
 * aconteceu: {@link #registrar} nunca lança. Falha (inclusive inteiro acima de 2^63-1, que no Python é o OverflowError do
 * sqlite3) vira o ERROR e nada é gravado. O jid é o recebido (a conversa pode ter sido apagada durante a chamada).
 */
@Component
public class RegistroDeUso {

	private static final Logger log = LoggerFactory.getLogger(RegistroDeUso.class);
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final BigInteger MAIOR_INTEIRO_DO_SQLITE = BigInteger.valueOf(Long.MAX_VALUE);

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TabelaDePrecos precos;

	RegistroDeUso(JdbcClient jdbc, Clock relogio, TabelaDePrecos precos) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.precos = precos;
	}

	public void registrar(long conversaId, String jid, Long agenteId, String modelo, String tipo, JsonNode usage) {
		try {
			ContagensDeUso n = ContagensDeUso.de(usage);
			double custo = precos.custoUsd(modelo, usage);
			jdbc.sql("INSERT INTO uso (conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, "
					+ "tokens_cache_gravado, tokens_saida, buscas_web, custo_usd, criado_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
					.params(conversaId, jid, agenteId, modelo, tipo, cabe(n.tokensEntrada()), cabe(n.tokensCacheLido()),
							cabe(n.tokensCacheGravado()), cabe(n.tokensSaida()), cabe(n.buscasWeb()), custo,
							LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS))
					.update();
		}
		catch (Exception falha) {
			log.error("Falha ao registrar o custo da chamada ({}, {})", tipo, modelo, falha);
		}
	}

	private static long cabe(BigInteger n) {
		if (n.compareTo(MAIOR_INTEIRO_DO_SQLITE) > 0) {
			throw new ArithmeticException("Python int too large to convert to SQLite INTEGER");
		}
		return n.longValue();
	}
}
