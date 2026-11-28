package br.com.confirmia.assistente.base.limites;

import java.math.BigDecimal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Os padrões dos limites (spec F3, D13), de quem não tem linha em {@code limite_do_cliente}: {@code assistente.limites.padrao.*}, e a partir de que
 * percentual do custo do mês sai o primeiro aviso ({@code assistente.limites.aviso-percentual}). Configuráveis sem build (ADR-010).
 */
@ConfigurationProperties("assistente.limites")
public record PropriedadesDosLimites(@DefaultValue Padrao padrao, @DefaultValue("80") int avisoPercentual) {

	public PropriedadesDosLimites {
		if (avisoPercentual < 1 || avisoPercentual > 99) {
			throw new IllegalArgumentException("assistente.limites.aviso-percentual precisa estar entre 1 e 99");
		}
	}

	/** Os limites de um cliente novo; {@code retomadasPorDia} é o teto de retomadas por número por dia (VR, D5) e {@code numeros}, quantos números ativos (C1, D14) e {@code usuarios}, quantos usuários ativos (P4, D16). */
	public record Padrao(@DefaultValue("20") BigDecimal custoIaMesUsd, @DefaultValue("200") int mensagensPorHora,
			@DefaultValue("50") int envioEmMassaPorDia, @DefaultValue("30") int retomadasPorDia, @DefaultValue("1") int numeros,
			@DefaultValue("3") int usuarios) {

		public Padrao {
			if (custoIaMesUsd.signum() < 0 || mensagensPorHora < 0 || envioEmMassaPorDia < 0 || retomadasPorDia < 0 || numeros < 0 || usuarios < 0) {
				throw new IllegalArgumentException("assistente.limites.padrao.* não aceita valor negativo");
			}
		}
	}

	/** Os valores de sempre, para quem monta os limites sem o contexto do Spring. */
	public static PropriedadesDosLimites valoresDeSempre() {
		return new PropriedadesDosLimites(new Padrao(new BigDecimal("20"), 200, 50, 30, 1, 3), 80);
	}
}
