package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * QA da F3a (D6): inanição do cliente B quando as vagas são menores que o número de clientes com fila. A intercalação é refeita a cada volta e começa
 * sempre pelo mesmo cliente (a ordem do id), então com uma vaga e fila em A as conversas de A saem todas antes da primeira de B.
 */
@TestPropertySource(properties = "assistente.atendimento.concorrencia=1")
@Timeout(240)
class AgendadorInanicaoQaTest extends AgendadorEntreClientesBase {

	@BeforeEach
	void preparar() {
		semearB();
	}

	@Disabled("achado QA: com 1 vaga e 3 conversas vencidas em A e 1 em B, as voltas atendem A, A, A e só então B (a intercalação recomeça por A a cada volta, "
			+ "sem estado). Agendador.ciclo percorre o LinkedHashMap sempre na ordem de id do cliente; B só entra quando A esvazia. Com fila permanente em "
			+ "A, B nunca recebe vaga")
	@Test
	void caf3_2_qa_com_uma_vaga_e_fila_em_a_o_b_nao_espera_a_fila_inteira_de_a() {
		ligarSombra();
		clienteEm("atend-a", numA, CLI, "um");
		clienteEm("atend-a", numA, CLI2, "dois");
		clienteEm("atend-a", numA, CLI3, "três");
		vencer();
		var ordem = new ArrayList<Long>();
		for (int volta = 0; volta < 4; volta++) {
			List<Thread> criadas = ForaDoContexto.chamar(agendador::ciclo);
			assertThat(criadas).hasSize(1);
			esperar(criadas);
			ordem.add(empresa.conversas().stream().filter(c -> !ordem.contains(c)).findFirst().orElseThrow());
		}
		assertThat(ordem.indexOf(CONVERSA_DE_B)).as("B recebe vaga antes de A esgotar a fila: ordem " + ordem).isLessThan(3);
	}
}
