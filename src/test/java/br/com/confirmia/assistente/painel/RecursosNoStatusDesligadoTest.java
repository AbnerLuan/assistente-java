package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CAU3.1 (spec U3, D12): o {@code /api/status} do ATENDIMENTO diz se o suporte da equipe está ligado, para o menu esconder o link que daria 404. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.suporte.ativo=false"})
class RecursosNoStatusDesligadoTest extends BaseDePainel {

	@Test
	void cau3_1_status_do_atendimento_traz_recursos_suporte_false() {
		var s = corpo(obter("/api/status", tokenDoDono()));
		assertThat(s.get("recursos").get("suporte").asBoolean()).isEqualTo(false);
	}
}
