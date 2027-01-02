package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** CART.1, CART.2, CART.3 e CART.5 (spec RT), de ponta a ponta: o número em teste só responde ao telefone liberado; os outros contatos ficam só gravados. */
@Timeout(300)
@TestPropertySource(properties = "assistente.resposta-restrita.telefones=" + RespostaRestritaTest.NUMERO_RESTRITO + ":5542999990001")
class RespostaRestritaTest extends BaseDosPortesFinais {

	static final long NUMERO_RESTRITO = 2;
	private static final String CLI_SEM_NONO = "554299990001@s.whatsapp.net";

	@Autowired
	private ContatosIgnorados ignorados;

	@BeforeEach
	void ligarAIa() {
		assertThat(numA).as("o número restrito na configuração é o A").isEqualTo(NUMERO_RESTRITO);
		responderCom("A IA respondeu.");
		ligar("ia_primeiro");
	}

	@Test
	void cart1_o_telefone_liberado_e_respondido() {
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly("A IA respondeu.");
		assertThat(ignorados.ignorado(numA, CLI_SEM_NONO)).as("sem o nono dígito também").isFalse();
	}

	@Test
	void cart2_outro_contato_fica_so_gravado() {
		clienteEm("atend-a", numA, CLI2, "oi");
		vencer();
		rodarAgendador();
		assertThat(mensagensDe(numA, CLI2)).hasSize(1);
		assertThat(pedidos()).isEmpty();
		assertThat(empresa.quantos()).isZero();
		assertThat(enviadasAo(CLI2)).isEmpty();
		assertThat(ignorados.ignoradaDaConversa(conversaId(numA, CLI2))).as("a conferência antes do envio também barra").isTrue();
		assertThat(ignorados.ignorado(numA, "99887766554433@lid")).as("contato sem telefone").isTrue();
	}

	@Test
	void cart3_os_outros_numeros_respondem_a_todos() {
		ligar(numB, "ia_primeiro");
		clienteEm("atend-b", numB, CLI2, "oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI2)).containsExactly("A IA respondeu.");
	}

	@Test
	void cart5_nao_e_cliente_vale_para_o_telefone_liberado() {
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(pedidos()).isEmpty();
		assertThat(enviadasAo(CLI)).isEmpty();
	}
}
