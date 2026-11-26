package br.com.confirmia.assistente.base.limites;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Os limites do cliente do contexto (spec F3, D11): a linha dele em {@code limite_do_cliente} (o RLS devolve só a do cliente da conexão; a aplicação
 * só lê) ou, sem linha, os padrões da configuração (um cliente novo nasce limitado mesmo que o provisionamento esqueça a linha). {@code null} em
 * uma coluna é "sem limite".
 */
@Component
@EnableConfigurationProperties(PropriedadesDosLimites.class)
public class LimitesDoCliente {

	/** Os três tetos; {@code null} = sem limite. */
	public record Limites(@Nullable Integer mensagensPorHora, @Nullable BigDecimal custoIaMesUsd, @Nullable Integer envioEmMassaPorDia) {
	}

	private final JdbcClient jdbc;
	private final PropriedadesDosLimites propriedades;

	LimitesDoCliente(JdbcClient jdbc, PropriedadesDosLimites propriedades) {
		this.jdbc = jdbc;
		this.propriedades = propriedades;
	}

	public Limites doCliente() {
		return jdbc.sql("SELECT mensagens_por_hora, custo_ia_mes_usd, envio_em_massa_por_dia FROM limite_do_cliente").query((rs, i) -> {
			Object porHora = rs.getObject("mensagens_por_hora");
			Object porDia = rs.getObject("envio_em_massa_por_dia");
			return new Limites(porHora == null ? null : ((Number) porHora).intValue(), rs.getBigDecimal("custo_ia_mes_usd"),
					porDia == null ? null : ((Number) porDia).intValue());
		}).optional().orElseGet(this::padroes);
	}

	/**
	 * O teto de retomadas por número por dia (VR, D5): a coluna da linha do cliente, ou o padrão da configuração se a linha não existe ou a coluna é
	 * nula. A aplicação só lê; quem grava é a equipe.
	 */
	public int retomadasPorDia() {
		int padrao = propriedades.padrao().retomadasPorDia();
		List<Integer> linhas = jdbc.sql("SELECT coalesce(retomadas_por_dia, ?) FROM limite_do_cliente").param(padrao).query(Integer.class).list();
		return linhas.isEmpty() ? padrao : linhas.getFirst();
	}

	/**
	 * Quantos números ativos o cliente do contexto pode ter (spec C, D14): a coluna {@code numeros} da linha dele ({@code null} = sem limite, como o cliente 1) ou,
	 * sem linha, o padrão da configuração.
	 */
	public @Nullable Integer numeros() {
		// Optional por linha: uma linha com NULL (sem limite) não pode se confundir com a falta de linha (padrão)
		var linhas = jdbc.sql("SELECT numeros FROM limite_do_cliente").query((rs, i) -> {
			Object valor = rs.getObject("numeros");
			return valor == null ? Optional.<Integer>empty() : Optional.of(((Number) valor).intValue());
		}).list();
		return linhas.isEmpty() ? Integer.valueOf(propriedades.padrao().numeros()) : linhas.getFirst().orElse(null);
	}

	private Limites padroes() {
		var padrao = propriedades.padrao();
		return new Limites(padrao.mensagensPorHora(), padrao.custoIaMesUsd(), padrao.envioEmMassaPorDia());
	}
}
