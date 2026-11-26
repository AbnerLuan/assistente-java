package br.com.confirmia.assistente.atendimento.retomada;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** Os beans da retomada (VR) que não são componentes de uma classe só. */
@Configuration(proxyBeanMethods = false)
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaRetomada.class)
class BeansDaRetomada {

	/** As frases de "não quero mais receber" (D4), da configuração {@code assistente.retomada.palavras-de-saida}. */
	@Bean
	PalavrasDeSaida palavrasDeSaida(PropriedadesDaRetomada propriedades) {
		return new PalavrasDeSaida(propriedades.palavrasDeSaida());
	}
}
