package br.com.confirmia.assistente.base.limites;

import java.math.BigDecimal;
import java.util.List;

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
	 * Quantos números ativos o cliente do contexto pode ter (spec C, D14): a coluna {@code numeros} da linha dele ou, se a linha não existe ou a coluna é nula
	 * (a coluna é anulável), o padrão da configuração, como as retomadas por dia. Nunca é "sem limite": o cliente da instalação não passa pelo teto
	 * ({@code PortaoDoNumeroNovo}), e os outros sempre têm um número.
	 */
	public int numeros() {
		int padrao = propriedades.padrao().numeros();
		List<Integer> linhas = jdbc.sql("SELECT coalesce(numeros, ?) FROM limite_do_cliente").param(padrao).query(Integer.class).list();
		return linhas.isEmpty() ? padrao : linhas.getFirst();
	}

	/**
	 * Quantos usuários ativos o cliente do contexto pode ter (spec P, P4, D16): a coluna {@code usuarios} da linha dele ou, se a linha não existe ou a coluna é nula, o padrão
	 * da configuração ({@code assistente.limites.padrao.usuarios}), como os números. Para "sem limite", a equipe grava um número alto.
	 */
	public int usuarios() {
		int padrao = propriedades.padrao().usuarios();
		List<Integer> linhas = jdbc.sql("SELECT coalesce(usuarios, ?) FROM limite_do_cliente").param(padrao).query(Integer.class).list();
		return linhas.isEmpty() ? padrao : linhas.getFirst();
	}

	private Limites padroes() {
		var padrao = propriedades.padrao();
		return new Limites(padrao.mensagensPorHora(), padrao.custoIaMesUsd(), padrao.envioEmMassaPorDia());
	}
}
