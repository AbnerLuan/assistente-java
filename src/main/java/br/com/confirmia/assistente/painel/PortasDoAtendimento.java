package br.com.confirmia.assistente.painel;

import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As portas de entrada do ATENDIMENTO (spec U3, D10): a saúde em {@code GET /saude} (a raiz virou o redirect para o app) e os endereços públicos que a
 * página de vendas e os e-mails usam, na raiz do domínio ({@code /cadastro}, {@code /login}, {@code /termos/**}), levando para o mesmo caminho sob
 * {@code /admin}. O destino é sempre {@code /admin} + o caminho recebido, que começa por um dos três prefixos: nunca sai do domínio. Fora do catálogo de
 * permissões (o interceptor só vigia {@code /api/**}).
 */
@RestController
@NoPerfilAtendimento
final class PortasDoAtendimento {

	@GetMapping("/saude")
	ResponseEntity<byte[]> saude() {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8));
	}

	@GetMapping({"/cadastro", "/login", "/termos/{*caminho}"})
	ResponseEntity<Void> paraOApp(HttpServletRequest pedido) {
		String consulta = pedido.getQueryString();
		String destino = "/admin" + pedido.getRequestURI() + (consulta == null ? "" : "?" + consulta);
		return ResponseEntity.status(302).header(HttpHeaders.LOCATION, destino).build();
	}
}
