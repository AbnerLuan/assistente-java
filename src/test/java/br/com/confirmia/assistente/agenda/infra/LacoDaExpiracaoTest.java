package br.com.confirmia.assistente.agenda.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;

/** CAG1.9 (subida): o laço de 60 s só sobe com a chave geral da agenda e com as tarefas de fundo ligadas; cada volta só vence os pendentes dos clientes com o portão aberto. */
class LacoDaExpiracaoTest {

	private static LacoDaExpiracao laco(boolean chave, boolean tarefasDeFundo, boolean funcao, OperacoesDaAgenda operacoes) {
		var percurso = mock(PercursoDosClientes.class);
		when(percurso.paraCada(any(), anyString(), any())).thenAnswer(chamada -> {
			Consumer<IdDoCliente> trabalho = chamada.getArgument(2);
			trabalho.accept(new IdDoCliente(1));
			return new PercursoDosClientes.Resultado(1, 0);
		});
		var portao = mock(PortaoDaAgenda.class);
		when(portao.chaveLigada()).thenReturn(chave);
		when(portao.valeParaCliente()).thenReturn(chave && funcao);
		return new LacoDaExpiracao(percurso, portao, operacoes, tarefasDeFundo);
	}

	@Test
	void so_sobe_com_a_chave_e_as_tarefas_de_fundo() {
		for (boolean chave : new boolean[]{true, false}) {
			for (boolean tarefas : new boolean[]{true, false}) {
				var laco = laco(chave, tarefas, true, mock(OperacoesDaAgenda.class));
				laco.start();
				try {
					assertThat(laco.isRunning()).as("chave=" + chave + ", tarefas de fundo=" + tarefas).isEqualTo(chave && tarefas);
				}
				finally {
					laco.stop();
				}
				assertThat(laco.isRunning()).isFalse();
			}
		}
	}

	@Test
	void a_volta_so_vence_o_cliente_com_o_portao_aberto() {
		var operacoes = mock(OperacoesDaAgenda.class);
		when(operacoes.expirarVencidos()).thenReturn(3);
		assertThat(laco(true, false, true, operacoes).voltarEmCadaCliente()).isEqualTo(3);
		var fechada = mock(OperacoesDaAgenda.class);
		assertThat(laco(true, false, false, fechada).voltarEmCadaCliente()).isZero();
		verify(fechada, never()).expirarVencidos();
	}
}
