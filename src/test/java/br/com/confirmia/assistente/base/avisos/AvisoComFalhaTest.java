package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.email.CotaDeEmail;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;

/** Spec J, D1: falhas de banco no envio (antes e depois da entrega) e termo sem versão vigente. */
class AvisoComFalhaTest extends BaseDosAvisos {

	@Autowired
	AvisoDoFimDoTeste aviso;
	@MockitoSpyBean
	EnvioDeEmail envio;
	@MockitoSpyBean
	CotaDeEmail cota;
	@MockitoSpyBean
	DocumentosVigentes termos;

	private PercursoDosClientes.Resultado volta() {
		return ForaDoContexto.chamar(aviso::volta);
	}

	private void tresClientes() {
		for (long c : new long[]{2, 3, 4}) {
			clienteComResponsavel(c, "ativo", "c" + c + "@exemplo.test");
			aprovadoEm(c, "2026-10-01T10:00:00-03:00");
		}
	}

	@Test
	void falha_de_banco_no_primeiro_de_tres_solta_so_a_reserva_dele_e_os_outros_saem() {
		tresClientes();
		doThrow(new IllegalStateException("banco fora")).doCallRealMethod().when(envio).enviar(any(), any());

		var resultado = volta();

		assertThat(resultado.falhas()).isEqualTo(1);
		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("c3@exemplo.test", "c4@exemplo.test");
		assertThat(avisosGravados(2)).as("a reserva do que não saiu foi solta").isZero();
		assertThat(avisosGravados(3) + avisosGravados(4)).isEqualTo(2);

		doCallRealMethod().when(envio).enviar(any(), any());
		volta();
		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("c3@exemplo.test", "c4@exemplo.test", "c2@exemplo.test");
	}

	@Test
	void falha_de_banco_ao_contar_a_cota_depois_da_entrega_mantem_a_reserva_e_nao_repete() {
		tresClientes();
		doThrow(new IllegalStateException("banco fora")).doCallRealMethod().when(cota).registrar();

		var resultado = volta();

		assertThat(resultado.falhas()).isZero();
		assertThat(carteiro.enviados()).hasSize(3);
		assertThat(avisosGravados(2) + avisosGravados(3) + avisosGravados(4)).isEqualTo(3);
		volta();
		assertThat(carteiro.enviados()).hasSize(3);
	}

	@Test
	void j7_sem_versao_vigente_do_termo_do_teste_o_link_nao_e_inventado_e_nada_e_enviado_nem_reservado() {
		tresClientes();
		doReturn(Optional.empty()).when(termos).vigente("termo-do-teste");

		var resultado = volta();

		assertThat(resultado.falhas()).isZero();
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(avisosGravados(2) + avisosGravados(3) + avisosGravados(4)).isZero();
	}
}
