package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/** CA12.27 (vagas) e CA12.33 (limite por hora com envios em paralelo, threads reais). ATENDIMENTO_LLM_CONCORRENCIA=2. */
@TestPropertySource(properties = "assistente.atendimento.concorrencia=2")
@Timeout(240)
class ConcorrenciaDoisTest extends BaseDoAgendador {

	// port: test_spec05_endpoint_sombra.py::test_ca05_14_no_maximo_concorrencia_pedidos_simultaneos
	@Test
	void ca12_27_com_concorrencia_2_e_5_vencidas_saem_2_tarefas_e_as_outras_nos_ciclos_seguintes() {
		ligarSombra();
		ligar(numB, "sombra");
		for (int i = 10; i < 15; i++) {
			clienteEm("atend-a", numA, "55429999900" + i + SUFIXO, "oi");
		}
		vencer();
		empresa.pendurar();
		var primeira = agendador.ciclo();
		assertThat(primeira).hasSize(2);
		assertThat(empresa.aguardarEntradas(2)).isTrue();
		assertThat(agendador.ciclo()).isEmpty();
		assertThat(empresa.entradas()).isEqualTo(2);
		assertThat(contar("atendimento_pedido", "concluido_em IS NULL")).isEqualTo(2);
		empresa.liberar();
		esperar(primeira);
		var todas = new ArrayList<>(primeira);
		while (true) {
			var novas = agendador.ciclo();
			if (novas.isEmpty()) {
				break;
			}
			assertThat(novas.size()).isLessThanOrEqualTo(2);
			todas.addAll(novas);
			esperar(novas);
		}
		assertThat(todas).hasSize(5);
		assertThat(empresa.maximoSimultaneo()).isLessThanOrEqualTo(2);
		assertThat(pedidos()).hasSize(5);
		assertThat(pedidos().stream().allMatch(p -> "nao_responder".equals(p.get("acao")) || "responder".equals(p.get("acao")))).isTrue();
	}

	// port: test_spec12_nuvem.py::test_concorrencia_limita_as_chamadas_da_nuvem (vagas = concorrência - em processo)
	@Test
	void ca12_27_as_vagas_sao_a_concorrencia_menos_as_conversas_em_processo() {
		ligarSombra();
		clienteEm("atend-a", numA, CLI, "um");
		clienteEm("atend-a", numA, CLI2, "dois");
		clienteEm("atend-a", numA, CLI3, "três");
		vencer();
		assertThat(provedorAtendimento.concorrencia()).isEqualTo(2);
		assertThat(rodarAgendador()).isEqualTo(2);
		assertThat(rodarAgendador()).isEqualTo(1);
	}
}
