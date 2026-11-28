package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** D9 (spec P, P3): a franquia vem de {@code assistente.painel-cliente.franquia-respostas} (o padrão, 3000, está em {@link UsoDoClienteTest}); um valor próprio vale. Só informa, nunca bloqueia. */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.painel-cliente.franquia-respostas=500"})
class UsoComFranquiaPropriaTest extends BaseDoPainelDoCliente {

	@Test
	void d9_a_franquia_configurada_aparece_no_uso() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of());
		assertThat(corpo(obterFora("/api/cliente/uso", token)).get("franquia").asInt()).isEqualTo(500);
	}
}
