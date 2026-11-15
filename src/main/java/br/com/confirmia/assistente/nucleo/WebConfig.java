package br.com.confirmia.assistente.nucleo;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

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
}
