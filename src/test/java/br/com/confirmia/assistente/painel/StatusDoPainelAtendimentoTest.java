package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CA05.1 (D4) no perfil ATENDIMENTO: o {@code evolution.estado} vem {@code null} e a Evolution não é chamada, mesmo com
 * principal conectado; os outros campos seguem. Portado de test_spec33_status.py (ATENDIMENTO não consulta a Evolution).
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class StatusDoPainelAtendimentoTest extends BaseDePainel {

	@Test
	void ca05_1_atendimento_devolve_estado_nulo_e_nao_chama_a_evolution() {
		principal("atend-teste");
		evo.instancia("atend-teste", "open", null);
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var evolution = corpo(r).get("evolution");
		assertThat(chaves(evolution)).containsExactly("estado");
		assertThat(evolution.get("estado").isNull()).isTrue();
		assertThat(evo.pedidos()).as("a Evolution nem é consultada no ATENDIMENTO").isEmpty();
	}

	@Test
	void ca05_1_atendimento_mantem_os_outros_campos_e_o_perfil() {
		long n = principal("atend-teste");
		numero("atend-b", "B", 0, 1, "desconectado");
		numero("atend-c", "C", 0, 0, "conectado");
		conversa(n, "5500000000001@s.whatsapp.net", null, null, 1, null);
		var s = corpo(obter("/api/status", tokenDoDono()));
		assertThat(chaves(s)).containsExactlyInAnyOrder("evolution", "conversas", "ultima_mensagem_em", "numeros", "perfil",
				"outro_painel", "recursos");
		assertThat(s.get("perfil").asString()).isEqualTo("ATENDIMENTO");
		assertThat(s.get("numeros").get("conectados").asLong()).isEqualTo(1);
		assertThat(s.get("numeros").get("ativos").asLong()).isEqualTo(2);
		assertThat(chaves(s.get("conversas"))).containsExactlyInAnyOrder("total", "autorizadas", "pendentes");
		assertThat(s.get("conversas").get("total").asLong()).isEqualTo(1);
	}

	@Test
	void ca05_1_atendimento_usuario_sem_permissoes_alcanca_a_rota_e_sem_token_da_401() {
		assertThat(status(obter("/api/status", usuario("sem-nada")))).isEqualTo(200);
		assertThat(status(obter("/api/status", usuario("so-numeros", Map.of("numeros", "ver"))))).isEqualTo(200);
		espera(obter("/api/status", null), 401, AUSENTE);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca05_1_atendimento_sem_numero_principal_tambem_e_nulo() {
		var s = corpo(obter("/api/status", tokenDoDono()));
		assertThat(s.get("evolution").get("estado").isNull()).isTrue();
		assertThat(s.get("numeros").get("ativos").asLong()).isZero();
	}
}
