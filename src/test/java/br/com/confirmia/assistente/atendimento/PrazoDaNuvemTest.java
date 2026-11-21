package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * CA12.25 (prazo total, D4): assistente.atendimento.prazo-total=1s (300 s em produção, pela nucleo/PrazoTotal) com 30 s por etapa: o
 * prazo da chamada inteira estoura antes do timeout de leitura e vira {@code timeout}, sem travar outras conversas.
 */
@TestPropertySource(properties = { "assistente.atendimento.prazo-total=1s", "assistente.atendimento.nuvem.timeout=30s" })
@Timeout(120)
class PrazoDaNuvemTest extends BaseDaNuvem {

	// port: test_spec12_nuvem.py::test_ca12_4_prazo_total_vira_timeout, test_qa_spec05_volta1.py::test_qa_v1_prazo_total_com_handler_que_nunca_responde
	@Test
	void ca12_25_o_prazo_total_estoura_antes_do_timeout_da_etapa_e_vira_timeout() {
		ligarSombra();
		PonteDasFalsas.nuvemPadrao(Nuvem.silencio());
		long t0 = System.nanoTime();
		cicloCom("oi");
		long gasto = (System.nanoTime() - t0) / 1_000_000;
		var p = pedidoUnico();
		assertThat(p.get("erro")).isEqualTo("timeout");
		assertThat(p.get("concluido_em")).isNotNull();
		assertThat(gasto).isLessThan(10_000);
		assertThat(usos()).isEmpty();
	}

	// port: test_qa_spec05_volta1.py::test_qa_v1_prazo_estourado_no_agendador_nao_trava_outras_conversas
	@Test
	void ca12_25_o_prazo_estourado_numa_conversa_nao_trava_as_outras() {
		ligarSombra();
		PonteDasFalsas.nuvemRoteiro(Nuvem.silencio(), Nuvem.naoResponder("ok"));
		clienteEm("atend-a", numA, CLI, "um");
		clienteEm("atend-a", numA, CLI2, "dois");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(2);
		var erros = pedidos().stream().map(p -> (String) p.get("erro")).sorted(java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())).toList();
		assertThat(erros).isEqualTo(java.util.Arrays.asList(null, "timeout"));
		assertThat(usos()).hasSize(1);
	}
}
