package br.com.confirmia.assistente.atendimento.nicho;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração do modelo de nicho (spec "Atendimento que vende", fatia VE, ADR-010): {@code assistente.modelo-de-nicho.*}. Com {@code ativo} desligado o
 * prompt é o de hoje, mesmo para um número com nicho, e as rotas respondem 404.
 *
 * @param local onde moram os modelos (uma pasta por nicho); só os testes trocam
 */
@ConfigurationProperties("assistente.modelo-de-nicho")
public record PropriedadesDoNicho(@DefaultValue("false") boolean ativo, @DefaultValue("classpath*:nichos") String local) {
}
