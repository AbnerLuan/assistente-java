package br.com.confirmia.assistente.atendimento;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A chave do próximo passo com resumo (spec "Atendimento que vende", fatia VP, D13): {@code assistente.proximo-passo.*}. Desligada, o campo
 * {@code proximo_passo} não vai na ferramenta {@code decidir}, é ignorado se vier e nada é gravado.
 *
 * @param ativo liga o resumo do pré-agendamento
 */
@ConfigurationProperties("assistente.proximo-passo")
public record PropriedadesDoProximoPasso(@DefaultValue("false") boolean ativo) {
}
