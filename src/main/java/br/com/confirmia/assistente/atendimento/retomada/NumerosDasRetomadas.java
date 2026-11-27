package br.com.confirmia.assistente.atendimento.retomada;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os números das retomadas para o Início do painel do cliente (spec V, D8): só contagens do cliente do contexto (o RLS filtra), nunca telefone nem texto do contato. "Enviadas" e "responderam" contam conversas (ver {@link #contar}).
 */
@Component
@NoPerfilAtendimento
public class NumerosDasRetomadas {

	/** {@code enviadas} e {@code responderam}, os dois campos do {@code retomadas} do Início. */
	public record Contagem(long enviadas, long responderam) {
	}

	private final JdbcClient jdbc;

	NumerosDasRetomadas(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Conta no intervalo {@code [inicio, fim)} (datas ISO do banco, como os indicadores), sempre por conversa: {@code enviadas} são as conversas com ao menos uma tentativa
	 * {@code enviada} ou {@code incerta} no período; {@code responderam} são, dessas mesmas conversas, as que têm o evento {@code retomada_respondida} depois do envio. Então
	 * {@code responderam <= enviadas}, sempre.
	 */
	public Contagem contar(String inicio, String fim) {
		return jdbc
				.sql("SELECT count(DISTINCT e.conversa_id) AS enviadas, count(DISTINCT e.conversa_id) FILTER (WHERE EXISTS (SELECT 1 FROM atendimento_evento v "
						+ "WHERE v.conversa_id = e.conversa_id AND v.tipo = 'retomada_respondida' AND v.criado_em >= coalesce(e.enviada_em, e.reservada_em))) AS responderam "
						+ "FROM retomada_envio e WHERE e.estado IN ('enviada', 'incerta') AND coalesce(e.enviada_em, e.reservada_em) >= ? AND coalesce(e.enviada_em, e.reservada_em) < ?")
				.params(inicio, fim).query((rs, i) -> new Contagem(rs.getLong("enviadas"), rs.getLong("responderam"))).single();
	}
}
