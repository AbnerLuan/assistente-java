package br.com.confirmia.assistente.atendimento.retomada;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os números das retomadas para o Início do painel do cliente (spec V, D8): só contagens do cliente do contexto (o RLS filtra), nunca telefone nem texto do contato. "Enviadas" são as
 * tentativas com estado {@code enviada} no período; "responderam" são as conversas com o evento {@code retomada_respondida} no período.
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

	/** Conta no intervalo {@code [inicio, fim)} (datas ISO do banco, como os indicadores). */
	public Contagem contar(String inicio, String fim) {
		long enviadas = jdbc.sql(
				"SELECT count(*) FROM retomada_envio WHERE estado = 'enviada' AND coalesce(enviada_em, reservada_em) >= ? AND coalesce(enviada_em, reservada_em) < ?")
				.params(inicio, fim).query(Long.class).single();
		long responderam = jdbc
				.sql("SELECT count(DISTINCT conversa_id) FROM atendimento_evento WHERE tipo = 'retomada_respondida' AND criado_em >= ? AND criado_em < ?")
				.params(inicio, fim).query(Long.class).single();
		return new Contagem(enviadas, responderam);
	}
}
