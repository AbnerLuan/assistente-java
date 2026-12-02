package br.com.confirmia.assistente.custos;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import org.jspecify.annotations.Nullable;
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
	private final org.springframework.transaction.support.TransactionTemplate transacao;

	public RegistroDeUso(JdbcClient jdbc, Clock relogio, TabelaDePrecos precos, org.springframework.transaction.support.TransactionTemplate transacao) {
		this.transacao = transacao;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.precos = precos;
	}

	/** As versões das camadas da IA que montaram o contexto da chamada (spec I1, CAI1.3); vazias nas chamadas que não as usam. */
	public record VersoesDaIa(@Nullable Integer regrasFixas, @Nullable String segmento, @Nullable Integer segmentoVersao) {

		public static final VersoesDaIa NENHUMA = new VersoesDaIa(null, null, null);
	}

	public void registrar(long conversaId, String jid, @Nullable Long agenteId, String modelo, String tipo, JsonNode usage) {
		registrar(conversaId, jid, agenteId, modelo, tipo, usage, VersoesDaIa.NENHUMA);
	}

	public void registrar(long conversaId, String jid, @Nullable Long agenteId, String modelo, String tipo, JsonNode usage, VersoesDaIa versoes) {
		try {
			ContagensDeUso n = ContagensDeUso.de(usage);
			double custo = precos.custoUsd(modelo, usage);
			// Lista (e não varargs): as versões podem ser nulas, e o NullAway não olha dentro de uma lista
			var valores = new java.util.ArrayList<Object>(java.util.Arrays.<Object>asList(conversaId, jid, agenteId, modelo, tipo, cabe(n.tokensEntrada()),
					cabe(n.tokensCacheLido()), cabe(n.tokensCacheGravado()), cabe(n.tokensSaida()), cabe(n.buscasWeb()), custo,
					LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS)));
			valores.add(versoes.regrasFixas());
			valores.add(versoes.segmento());
			valores.add(versoes.segmentoVersao());
			jdbc.sql("INSERT INTO uso (conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, "
					+ "tokens_cache_gravado, tokens_saida, buscas_web, custo_usd, criado_em, ia_regras_versao, ia_segmento, ia_segmento_versao) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
					.params(valores).update();
		}
		catch (Exception falha) {
			log.error("Falha ao registrar o custo da chamada ({}, {})", tipo, modelo, falha);
		}
	}

	/** O custo de uma chamada que não é de conversa nenhuma (spec AG2, DAG2.12): {@code conversa_id} nulo e {@code jid} "-". Nunca lança, como {@link #registrar}. */
	public void registrarSemConversa(String modelo, String tipo, JsonNode usage) {
		try {
			ContagensDeUso n = ContagensDeUso.de(usage);
			double custo = precos.custoUsd(modelo, usage);
			jdbc.sql("INSERT INTO uso (conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, tokens_saida, buscas_web, custo_usd, criado_em) "
					+ "VALUES (NULL, '-', NULL, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS timestamptz))")
					.params(java.util.Arrays.<Object>asList(modelo, tipo, cabe(n.tokensEntrada()), cabe(n.tokensCacheLido()), cabe(n.tokensCacheGravado()), cabe(n.tokensSaida()),
							cabe(n.buscasWeb()), custo, agora()))
					.update();
		}
		catch (Exception falha) {
			log.error("Falha ao registrar o custo da chamada ({}, {})", tipo, modelo, falha);
		}
	}

	/**
	 * Reserva, de forma atômica, uma vaga de {@code limite} chamadas por hora do tipo para o cliente do contexto (spec AG2, DAG2.12): numa transação curta, sob uma trava por cliente e tipo, conta as
	 * linhas da última hora e, se há vaga, grava a tentativa em {@code uso} sem tokens e sem custo. A trava e a transação acabam antes da chamada ao modelo. Toda tentativa conta, também a que falha
	 * ou estoura o prazo. Vazio = limite atingido. Se a reserva não pode ser gravada, lança (quem chama recusa, sem chamar o modelo).
	 */
	public java.util.OptionalLong reservarSemConversa(String modelo, String tipo, int limite) {
		String desde = LocalDateTime.ofInstant(relogio.instant().minus(java.time.Duration.ofHours(1)), relogio.getZone()).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
		Long id = transacao.execute(status -> {
			// A trava é do cliente (o da conexão) e do tipo; vale até o fim desta transação curta
			jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended(app_cliente_atual()::text || ':' || ?, 0))) AS trava").param(tipo).query(Long.class).single();
			int usadas = jdbc.sql("SELECT count(*) FROM uso WHERE tipo = ? AND criado_em > CAST(? AS timestamptz)").params(tipo, desde).query(Integer.class).single();
			if (usadas >= limite) {
				return null;
			}
			return jdbc.sql("INSERT INTO uso (conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, tokens_saida, buscas_web, custo_usd, criado_em) "
					+ "VALUES (NULL, '-', NULL, ?, ?, 0, 0, 0, 0, 0, 0, CAST(? AS timestamptz)) RETURNING id").params(modelo, tipo, agora()).query(Long.class).single();
		});
		return id == null ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(id);
	}

	/** Completa a reserva com os tokens e o custo da resposta (a linha reservada é a única do custo: nada conta em dobro). Nunca lança. */
	public void completarReserva(long id, String modelo, JsonNode usage) {
		try {
			ContagensDeUso n = ContagensDeUso.de(usage);
			double custo = precos.custoUsd(modelo, usage);
			jdbc.sql("UPDATE uso SET tokens_entrada = ?, tokens_cache_lido = ?, tokens_cache_gravado = ?, tokens_saida = ?, buscas_web = ?, custo_usd = ? WHERE id = ?")
					.params(cabe(n.tokensEntrada()), cabe(n.tokensCacheLido()), cabe(n.tokensCacheGravado()), cabe(n.tokensSaida()), cabe(n.buscasWeb()), custo, id).update();
		}
		catch (Exception falha) {
			log.error("Falha ao registrar o custo da chamada (reserva, {})", modelo, falha);
		}
	}

	private String agora() {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	private static long cabe(BigInteger n) {
		if (n.compareTo(MAIOR_INTEIRO_DO_SQLITE) > 0) {
			throw new ArithmeticException("Python int too large to convert to SQLite INTEGER");
		}
		return n.longValue();
	}
}
