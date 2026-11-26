package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * CAF3.2, a justiça entre clientes (spec F3, F3a, D6) com duas vagas: A tem três respostas vencidas e B uma, logo depois. A volta lê as vencidas de cada
 * cliente e as intercala (A1, B1, A2, ...): as duas vagas são de A e de B, e B não espera A esvaziar a fila. A volta é chamada numa thread sem cliente.
 */
@TestPropertySource(properties = "assistente.atendimento.concorrencia=2")
@Timeout(240)
class AgendadorDuasVagasEntreClientesTest extends AgendadorEntreClientesBase {

	@BeforeEach
	void preparar() {
		semearB();
	}

	@Test
	void caf3_2_com_duas_vagas_uma_e_de_a_e_a_outra_e_de_b() {
		ligarSombra();
		clienteEm("atend-a", numA, CLI, "um");
		clienteEm("atend-a", numA, CLI2, "dois");
		clienteEm("atend-a", numA, CLI3, "três");
		vencer();
		assertThat(provedorAtendimento.concorrencia()).isEqualTo(2);
		empresa.pendurar();
		var primeira = ForaDoContexto.chamar(agendador::ciclo);
		assertThat(primeira).hasSize(2);
		assertThat(empresa.aguardarEntradas(2)).isTrue();
		assertThat(empresa.conversas()).as("uma vaga para cada cliente").contains(CONVERSA_DE_B).hasSize(2);
		assertThat(doBanco("SELECT string_agg(DISTINCT tenant_id::text, ',') FROM atendimento_pedido")).isEqualTo("1,2");
		empresa.liberar();
		esperar(primeira);
		var todas = new ArrayList<>(primeira);
		while (true) {
			var novas = ForaDoContexto.chamar(agendador::ciclo);
			if (novas.isEmpty()) {
				break;
			}
			todas.addAll(novas);
			esperar(novas);
		}
		assertThat(todas).as("as quatro conversas").hasSize(4);
		assertThat(doBanco("SELECT count(*) FROM atendimento_pedido WHERE tenant_id = 1")).isEqualTo("3");
		assertThat(doBanco("SELECT count(*) FROM atendimento_pedido WHERE tenant_id = 2")).isEqualTo("1");
	}
}
