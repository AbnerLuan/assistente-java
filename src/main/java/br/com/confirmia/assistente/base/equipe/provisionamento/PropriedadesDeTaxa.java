package br.com.confirmia.assistente.base.equipe.provisionamento;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Os limites de taxa do cadastro (spec C, C2, D16, {@code assistente.conta.taxa.*}): cadastros por IP por hora, e-mails por endereço e por IP por hora, cadastros novos por dia no
 * total e (C4) trocas do código do Google por IP por minuto. Os três últimos são os leads do site (spec LD, P5): por IP por hora, por número por dia e no total do dia.
 */
@ConfigurationProperties("assistente.conta.taxa")
public record PropriedadesDeTaxa(@DefaultValue("5") int cadastrosPorIpPorHora, @DefaultValue("3") int emailsPorEnderecoPorHora,
		@DefaultValue("20") int emailsPorIpPorHora, @DefaultValue("30") int cadastrosPorDia, @DefaultValue("10") int trocasDoGooglePorIpPorMinuto,
		@DefaultValue("8") int convitesPorResponsavelPorHora,
		@DefaultValue("10") int convitesPorClientePorHora, @DefaultValue("30") int convitesPorClientePorDia,
		@DefaultValue("5") int leadsPorIpPorHora, @DefaultValue("3") int leadsPorNumeroPorDia, @DefaultValue("200") int leadsPorDia,
		@DefaultValue("20") int leadsAvisosPorDia) {
}
