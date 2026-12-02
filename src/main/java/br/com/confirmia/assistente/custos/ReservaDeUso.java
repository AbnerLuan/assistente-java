package br.com.confirmia.assistente.custos;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.OptionalLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;

/**
 * A vaga por hora de uma chamada à Anthropic que não é de conversa nenhuma (spec AG2, DAG2.12). A vaga é reservada de forma atômica antes da chamada: numa transação curta, sob uma trava por
 * cliente e tipo, conta as linhas de {@code uso} da última hora e, havendo vaga, grava a tentativa sem tokens e sem custo; a trava e a transação acabam antes da chamada ao modelo. Toda
 * tentativa conta, também a que falha ou estoura o prazo. Depois da resposta, a mesma linha ganha os tokens e o custo: o custo continua numa linha só por chamada.
 */
@Component
public class ReservaDeUso {

	private static final Logger log = LoggerFactory.getLogger(ReservaDeUso.class);
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TabelaDePrecos precos;
	private final TransactionTemplate transacao;

	public ReservaDeUso(JdbcClient jdbc, Clock relogio, TabelaDePrecos precos, TransactionTemplate transacao) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.precos = precos;
		this.transacao = transacao;
	}

	/** Reserva uma das {@code limite} vagas por hora do tipo para o cliente do contexto; vazio = limite atingido. Se a reserva não grava, lança (quem chama recusa, sem chamar o modelo). */
	public OptionalLong reservar(String modelo, String tipo, int limite) {
		String desde = LocalDateTime.ofInstant(relogio.instant().minus(Duration.ofHours(1)), relogio.getZone()).truncatedTo(ChronoUnit.SECONDS)
				.format(SEGUNDOS);
		java.util.Optional<Long> id = transacao.execute(status -> {
			// A trava é do cliente (o da conexão) e do tipo; vale até o fim desta transação curta
			jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended(app_cliente_atual()::text || ':' || ?, 0))) AS trava").param(tipo)
					.query(Long.class).single();
			int usadas = jdbc.sql("SELECT count(*) FROM uso WHERE tipo = ? AND criado_em > CAST(? AS timestamptz)").params(tipo, desde).query(Integer.class)
					.single();
			if (usadas >= limite) {
				return java.util.Optional.<Long>empty();
			}
			return java.util.Optional.of(jdbc.sql(
					"INSERT INTO uso (conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, tokens_saida, buscas_web, custo_usd, criado_em) "
							+ "VALUES (NULL, '-', NULL, ?, ?, 0, 0, 0, 0, 0, 0, CAST(? AS timestamptz)) RETURNING id")
					.params(modelo, tipo, LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS)).query(Long.class).single());
		});
		return id == null || id.isEmpty() ? OptionalLong.empty() : OptionalLong.of(id.get());
	}

	/** Completa a reserva com os tokens e o custo da resposta. Nunca lança: o custo já aconteceu. */
	public void completar(long id, String modelo, JsonNode usage) {
		try {
			ContagensDeUso n = ContagensDeUso.de(usage);
			double custo = precos.custoUsd(modelo, usage);
			jdbc.sql(
					"UPDATE uso SET tokens_entrada = ?, tokens_cache_lido = ?, tokens_cache_gravado = ?, tokens_saida = ?, buscas_web = ?, custo_usd = ? WHERE id = ?")
					.params(RegistroDeUso.cabe(n.tokensEntrada()), RegistroDeUso.cabe(n.tokensCacheLido()), RegistroDeUso.cabe(n.tokensCacheGravado()),
							RegistroDeUso.cabe(n.tokensSaida()),
							RegistroDeUso.cabe(n.buscasWeb()), custo, id)
					.update();
		}
		catch (Exception falha) {
			log.error("Falha ao registrar o custo da chamada (reserva, {})", modelo, falha);
		}
	}
}
