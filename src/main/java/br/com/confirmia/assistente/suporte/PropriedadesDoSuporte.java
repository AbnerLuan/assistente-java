package br.com.confirmia.assistente.suporte;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração do suporte (spec Suporte, ADR-010): {@code assistente.suporte.ativo} é a chave (desligada por padrão: a operação de hoje não muda). A fotografia roda a cada
 * {@code fotografia.intervalo} (padrão 5 minutos); {@code fotografia.tarefas-de-fundo=false} desliga o laço (os testes chamam a volta direto).
 */
@ConfigurationProperties("assistente.suporte")
public record PropriedadesDoSuporte(@DefaultValue("false") boolean ativo, @DefaultValue Fotografia fotografia) {

	public record Fotografia(@DefaultValue("5m") Duration intervalo, @DefaultValue("true") boolean tarefasDeFundo) {

		public Fotografia {
			if (intervalo.isNegative() || intervalo.isZero()) {
				throw new IllegalArgumentException("assistente.suporte.fotografia.intervalo precisa ser positivo");
			}
		}
	}
}
