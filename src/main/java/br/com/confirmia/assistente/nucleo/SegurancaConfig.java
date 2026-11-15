package br.com.confirmia.assistente.nucleo;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * O Spring Security fica só como moldura (sem login, sem sessão, sem CSRF): quem confere token e permissão é o
 * {@link SessaoInterceptor}, para que os erros saiam no formato do FastAPI ({"detail": ...}).
 */
@Configuration
class SegurancaConfig {

	@Bean
	SecurityFilterChain cadeia(HttpSecurity http) throws Exception {
		http.csrf(csrf -> csrf.disable())
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(a -> a.anyRequest().permitAll());
		return http.build();
	}
}
