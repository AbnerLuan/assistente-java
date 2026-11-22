package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA15.19 com {@code ATENDIMENTO_PROVEDOR=nuvem} (e chave sintetica da falsa): o {@code provedor} da resposta vale nuvem e nada chama a
 * nuvem. Porte de test_spec12_nuvem.py::test_custos_do_numero_soma_so_as_conversas_dele (fixture nuvem_on) e
 * test_sugestoes_antigas_e_novas_com_o_selo.
 */
@TestPropertySource(properties = { "assistente.atendimento.provedor=nuvem" })
class CustosDoNumeroNaNuvemTest extends BaseDosIndicadores {

	@Override
	protected boolean anthropicPermitida() {
		return true; // o sentinela abaixo confere o que importa: zero POST /v1/messages
	}

	@Test
	void ca15_19_provedor_nuvem_e_a_soma_so_do_numero() {
		long a = conv(numA, J1);
		long b = conv(numB, J1);
		inserirUso(a, J1, 0.10, "2026-10-16T00:00:01");
		inserirUso(a, J1, 0.20, "2026-10-16T09:00:00");
		inserirUso(b, J1, 8.00, "2026-10-16T09:00:00");
		var g = get("/numeros/" + numA + "/custos").json();
		assertThat(g.path("provedor").asString()).isEqualTo("nuvem");
		assertThat(g.path("hoje").asDouble()).isEqualTo(0.30000000000000004);
		assertThat(g.path("ultimos_30_dias").asDouble()).isEqualTo(0.30000000000000004);
		var gb = get("/numeros/" + numB + "/custos").json();
		assertThat(gb.path("hoje").asDouble()).isEqualTo(8.0);
		assertThat(PonteDasFalsas.anthropicPedidos()).as("nada chama a nuvem").isZero();
	}

	@Test
	void ca15_15_sugestoes_trazem_o_selo_do_provedor_de_cada_pedido() {
		long c = conv(numA, J1);
		ped(c, "2026-10-16T13:00:00").sombra().provedor("empresa").salvar();
		ped(c, "2026-10-16T13:01:00").sombra().provedor("nuvem").salvar();
		var lista = get("/sugestoes").json();
		assertThat(lista.get(0).path("provedor").asString()).isEqualTo("nuvem");
		assertThat(lista.get(1).path("provedor").asString()).isEqualTo("empresa");
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
	}
}
