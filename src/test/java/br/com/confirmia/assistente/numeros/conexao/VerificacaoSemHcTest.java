package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.numeros.HealthchecksFalso;
import br.com.confirmia.assistente.numeros.NumerosComEvolution;

/** CA07.16 sem HC_NUMEROS_URL (D10): a verificacao atualiza o status e nao pinga. */
@TestPropertySource(properties = "assistente.hc-numeros-url=")
class VerificacaoSemHcTest extends NumerosComEvolution {

	@Autowired
	private VerificacaoDosNumeros verificacao;

	@org.junit.jupiter.api.BeforeEach
	void zerarHc() {
		HealthchecksFalso.compartilhado().zerar(); // singleton da JVM: ping de outra classe nao pode vazar
	}

	// port: test_verificacao_sem_hc_numeros_url_atualiza_status_sem_alerta
	@Test
	void ca07_16_sem_a_url_atualiza_o_status_sem_pingar_e_devolve_os_problemas() {
		evo.instancia(principal(), "close", null);
		jdbc.sql("UPDATE numero SET status = 'conectado', status_em = '2026-10-12T08:00:00' WHERE id = ?").param(idDoPrincipal).update();
		long joao = semearNumero("joao", "desconectado", "2026-10-12T09:30:00");
		evo.instancia("joao", "close", null);
		var problemas = verificacao.verificarNumeros();
		assertThat(problemas).hasSize(1);
		assertThat(problemas.getFirst()).startsWith("JOAO");
		assertThat(linha(idDoPrincipal).get("status")).isEqualTo("desconectado");
		assertThat(HealthchecksFalso.compartilhado().pings()).isEmpty();
		assertThat(joao).isPositive();
	}
}
