package br.com.confirmia.assistente.central;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * O prazo de cada chamada à Central ({@code assistente.central.timeout}); tem padrão, não é obrigatório. A URL, o token e o número
 * ({@code CENTRAL_URL/TOKEN/NUMERO}) continuam lidos por {@code Segredos}: a variável de ambiente crua vale mais que a propriedade.
 * As chaves da rotina de fundo seguem em {@code RotinaDaCentral}, onde {@code PrazoDoDesligamentoTest} confere o padrão de 20 s.
 */
@ConfigurationProperties("assistente.central")
public record CentralProperties(@DefaultValue("10s") Duration timeout) {
}
