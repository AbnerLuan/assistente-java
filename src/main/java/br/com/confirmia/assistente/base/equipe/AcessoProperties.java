package br.com.confirmia.assistente.base.equipe;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** A validade do token de acesso da equipe a um cliente ({@code assistente.equipe.acesso.validade}, padrão 60 minutos; spec F4, D9). */
@ConfigurationProperties("assistente.equipe.acesso")
public record AcessoProperties(@DefaultValue("60m") Duration validade) {

	public AcessoProperties {
		if (validade.isNegative() || validade.isZero()) {
			throw new IllegalArgumentException("assistente.equipe.acesso.validade precisa ser positiva");
		}
	}
}
