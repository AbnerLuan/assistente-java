package br.com.confirmia.assistente.base.empresa;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Liga {@code assistente.empresa.*} (spec CN, CN2) nos dois perfis (o molde dos e-mails recebe os dados em {@code base/email/IdentificacaoNosEmails}).
 */
@Configuration(proxyBeanMethods = false)
class ConfigDaIdentificacao {

	@Bean
	DadosDaEmpresa dadosDaEmpresa(@Value("${assistente.empresa.razao-social:}") String razaoSocial, @Value("${assistente.empresa.cnpj:}") String cnpj,
			@Value("${assistente.empresa.endereco:}") String endereco, @Value("${assistente.empresa.cidade:}") String cidade,
			@Value("${assistente.empresa.email:}") String email) {
		return DadosDaEmpresa.ligar(razaoSocial, cnpj, endereco, cidade, email);
	}
}
