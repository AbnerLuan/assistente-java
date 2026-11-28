package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** D9 (spec P, P3): franquia zero (ou menos) quer dizer "sem franquia": o campo continua no corpo, com {@code null}. */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.painel-cliente.franquia-respostas=0"})
class UsoSemFranquiaTest extends BaseDoPainelDoCliente {

	@Test
	void d9_franquia_zero_vira_sem_franquia() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of());
		var corpo = corpo(obterFora("/api/cliente/uso", token));
		assertThat(corpo.has("franquia")).isTrue();
		assertThat(corpo.get("franquia").isNull()).isTrue();
	}
}
