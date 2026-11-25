package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * CAF3.2 com uma vaga (spec F3, F3a, D6): a volta sempre cabe uma conversa só; A e B têm uma resposta vencida cada. Sem estado novo em memória, a
 * intercalação é refeita a cada volta: A (a primeira da ordem) sai na primeira, B na seguinte, cada um no seu cliente.
 */
@TestPropertySource(properties = "assistente.atendimento.concorrencia=1")
@Timeout(240)
class AgendadorUmaVagaEntreClientesTest extends AgendadorEntreClientesBase {

	@BeforeEach
	void preparar() {
		semearB();
	}

	@Test
	void caf3_2_com_uma_vaga_a_sai_primeiro_e_b_na_volta_seguinte() {
		ligarSombra();
		cliente("oi de A");
		vencer();
		assertThat(provedorAtendimento.concorrencia()).isEqualTo(1);
		assertThat(ForaDoContexto.chamar(this::rodarAgendador)).isEqualTo(1);
		assertThat(empresa.conversas()).containsExactly(conversaId(numA, CLI));
		assertThat(ForaDoContexto.chamar(this::rodarAgendador)).isEqualTo(1);
		assertThat(empresa.conversas()).containsExactly(conversaId(numA, CLI), CONVERSA_DE_B);
		assertThat(ForaDoContexto.chamar(this::rodarAgendador)).isZero();
		assertThat(doBanco("SELECT string_agg(conversa_id || ':' || tenant_id, ',' ORDER BY conversa_id) FROM atendimento_pedido"))
				.isEqualTo(conversaId(numA, CLI) + ":1," + CONVERSA_DE_B + ":2");
	}
}
