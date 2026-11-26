package br.com.confirmia.assistente.base.limites;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O que o cliente do contexto já consumiu (spec F3, D11), contado das tabelas que já existem e sempre sob o RLS dele (o SQL não escreve a coluna do cliente,
 * o banco filtra). Nada fica em memória: duas instâncias contam o mesmo. O mês e a hora são os do {@link Clock} (o fuso da instalação).
 */
@Component
public class ConsumoDoCliente {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final JdbcClient jdbc;
	private final Clock relogio;

	ConsumoDoCliente(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Custo de IA (soma de {@code uso.custo_usd}) desde o primeiro dia do mês. */
	public BigDecimal custoDoMes() {
		LocalDate primeiro = LocalDate.now(relogio).withDayOfMonth(1);
		String inicio = primeiro.toString();
		String proximo = primeiro.plusMonths(1).toString();
		// Soma em numeric (0,1 + 0,7 é 0,8 exato, não 0,7999...) e só do mês: o dia 1 do mês seguinte fica de fora; custo NaN não entra
		return jdbc.sql("SELECT coalesce(sum(custo_usd::numeric), 0) FROM uso WHERE criado_em >= ? AND criado_em < ? AND custo_usd <> 'NaN'")
				.params(inicio, proximo).query(BigDecimal.class).single();
	}

	/** Mensagens que o cliente enviou na última hora (janela móvel). */
	public int mensagensNaUltimaHora() {
		return jdbc.sql("SELECT count(*) FROM mensagem_enviada WHERE enviada_em >= ?").param(haUmaHora()).query(Integer.class).single();
	}

	/**
	 * Quando a janela de uma hora volta a ter vaga para {@code limite} mensagens: a hora em que sai da janela a {@code limite}-ésima mais recente.
	 * Vazio quando não há como calcular (limite zero ou nada na janela).
	 */
	public Optional<LocalDateTime> vagaDeMensagemEm(int limite) {
		if (limite < 1) {
			return Optional.empty();
		}
		return jdbc.sql("SELECT enviada_em FROM mensagem_enviada WHERE enviada_em >= ? ORDER BY enviada_em DESC OFFSET ? LIMIT 1")
				.param(haUmaHora()).param(limite - 1).query(String.class).optional().map(texto -> LocalDateTime
						.ofInstant(LocalDateTime.parse(texto).atZone(relogio.getZone()).toInstant().plus(Duration.ofHours(1)), relogio.getZone()));
	}

	/** Itens de envio em massa reservados hoje ({@code enviando}, {@code enviado} ou {@code incerto}), somando os números do cliente. */
	public int envioEmMassaHoje() {
		LocalDate hoje = LocalDate.now(relogio);
		return jdbc.sql("SELECT count(*) FROM atendimento_envio_item WHERE estado IN ('enviando','enviado','incerto') "
				+ "AND reservado_em >= ? AND reservado_em < ?").params(hoje.toString(), hoje.plusDays(1).toString()).query(Integer.class).single();
	}

	private String haUmaHora() {
		// Uma hora real (pelo Instant), não de parede: na virada do horário de verão a janela não vira 0 nem 2 horas
		return LocalDateTime.ofInstant(relogio.instant().minus(Duration.ofHours(1)), relogio.getZone()).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}
}
