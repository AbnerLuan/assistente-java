package br.com.confirmia.assistente.base.seguranca;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.FormContentFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;

@Configuration
class WebConfig implements WebMvcConfigurer {

	private final SessaoInterceptor sessao;

	WebConfig(SessaoInterceptor sessao) {
		this.sessao = sessao;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(sessao).addPathPatterns("/api/**");
	}

	/**
	 * Nenhuma rota usa formulário. O FormContentFilter padrão do Spring Boot leria o corpo inteiro (sem limite) de
	 * PUT/PATCH/DELETE form-urlencoded antes do SessaoInterceptor: furaria o teto de 1 MiB e mudaria o 422 do CA02.17 (o
	 * Python trata esse corpo como bytes). Este bean nunca filtra, e com ele a autoconfiguração não cria o padrão. Em
	 * código, e não por propriedade, para valer também nos testes (o application.properties de teste substitui o de main).
	 */
	@Bean
	FormContentFilter formContentFilter() {
		return new FormContentFilter() {
			@Override
			protected boolean shouldNotFilter(HttpServletRequest request) {
				return true;
			}
		};
	}
}
