package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec X, lote 6 (X20, CAX20.7): a conta que a equipe marcou como teste não recebe o e-mail de fim do teste (o teste não corre); a conta comum, no mesmo dia, recebe. Relógio fixo, carteiro
 * falso, só endereços de exemplo.test.
 */
class AvisoDoFimDoTesteContaDeTesteTest extends BaseDosAvisos {

	@Autowired
	AvisoDoFimDoTeste aviso;

	private void clienteEmTeste(long cliente, String email) {
		clienteComResponsavel(cliente, "ativo", email);
		aprovadoEm(cliente, "2026-10-01T10:00:00-03:00");
	}

	@Test
	void cax20_7_a_conta_marcada_nao_recebe_o_aviso_e_a_comum_recebe() {
		clienteEmTeste(2, "marcada@exemplo.test");
		clienteEmTeste(3, "comum@exemplo.test");
		executarNaCamada("UPDATE equipe.ativacao SET conta_de_teste = true WHERE cliente_id = 2");

		var resultado = ForaDoContexto.chamar(aviso::volta);

		assertThat(resultado.falhas()).isZero();
		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("comum@exemplo.test");
		assertThat(avisosGravados(2)).as("nada reservado para a marcada").isZero();
		assertThat(avisosGravados(3)).isEqualTo(1);
	}

	@Test
	void cax20_7_tirada_a_marca_o_aviso_do_dia_sai() {
		clienteEmTeste(2, "marcada@exemplo.test");
		executarNaCamada("UPDATE equipe.ativacao SET conta_de_teste = true WHERE cliente_id = 2");
		ForaDoContexto.chamar(aviso::volta);
		assertThat(carteiro.enviados()).isEmpty();

		executarNaCamada("UPDATE equipe.ativacao SET conta_de_teste = false WHERE cliente_id = 2");
		ForaDoContexto.chamar(aviso::volta);
		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("marcada@exemplo.test");
	}
}
