package br.com.confirmia.assistente.base.seguranca;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * O Spring Security fica só como moldura (sem login, sem sessão, sem CSRF): quem confere token e permissão é o
 * {@link SessaoInterceptor}, para que os erros saiam no formato do FastAPI ({"detail": ...}).
 */
@Configuration
class SegurancaConfig {

	/**
	 * O ping e o painel estático (spec 18b, D3): como o Python, sem Cache-Control próprio nos arquivos (só o index leva "no-cache", posto pelo
	 * controller). O Spring Security poria "no-store" em tudo, e o build do Angular, que tem nome com hash, nunca ficaria em cache.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain painel(HttpSecurity http) throws Exception {
		http.securityMatcher("/", "/admin", "/admin/**")
				.csrf(csrf -> csrf.disable())
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.headers(h -> h.cacheControl(c -> c.disable()))
				.authorizeHttpRequests(a -> a.anyRequest().permitAll());
		return http.build();
	}

	@Bean
	SecurityFilterChain cadeia(HttpSecurity http) throws Exception {
		http.csrf(csrf -> csrf.disable())
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(a -> a.anyRequest().permitAll());
		return http.build();
	}
}
