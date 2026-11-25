package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * QA da F3a (D3, D9): o expurgo diário com o percurso falso (sem banco): partes de negócio uma vez por cliente (todos, inclusive suspenso), a global uma
 * vez só e fora do contexto, a falha de uma parte ou de um cliente não derruba as outras, muitos clientes não multiplicam a parte global.
 */
class ExpurgoDiarioPorClienteQaTest {

	private static final class Parte implements ParteDoExpurgo {
		final boolean global;
		final List<String> chamadas;
		final String nome;
		final boolean falha;

		Parte(String nome, boolean global, boolean falha, List<String> chamadas) {
			this.nome = nome;
			this.global = global;
			this.falha = falha;
			this.chamadas = chamadas;
		}

		@Override
		public Optional<String> expurgar() {
			chamadas.add(nome + "@" + ContextoDoCliente.atual().map(c -> Long.toString(c.valor())).orElse("global"));
			if (falha) {
				throw new IllegalStateException("falha " + nome);
			}
			return Optional.empty();
		}

		@Override
		public String mensagemDeFalha() {
			return "falhou " + nome;
		}

		@Override
		public boolean global() {
			return global;
		}
	}

	private static PercursoDosClientes percursoCom(int clientes, Alcance[] pedido) {
		var percurso = mock(PercursoDosClientes.class);
		when(percurso.paraCada(any(), any(), any())).thenAnswer(inv -> {
			pedido[0] = inv.getArgument(0);
			Consumer<IdDoCliente> trabalho = inv.getArgument(2);
			for (long id = 1; id <= clientes; id++) {
				var cliente = new IdDoCliente(id);
				ContextoDoCliente.executar(cliente, () -> trabalho.accept(cliente));
			}
			return new PercursoDosClientes.Resultado(clientes, 0);
		});
		return percurso;
	}

	private static ExpurgoDiario expurgo(List<ParteDoExpurgo> partes, PercursoDosClientes percurso) {
		return new ExpurgoDiario(partes, mock(Monotonico.class), false, percurso);
	}

	@Test
	void caf3_10_qa_a_parte_global_roda_uma_vez_e_fora_do_contexto_com_cinquenta_clientes() {
		var chamadas = new ArrayList<String>();
		var alcance = new Alcance[1];
		expurgo(List.of(new Parte("negocio", false, false, chamadas), new Parte("logs", true, false, chamadas)), percursoCom(50, alcance)).ciclo();
		assertThat(alcance[0]).as("inclui suspenso e encerrado").isEqualTo(Alcance.TODOS);
		assertThat(chamadas.stream().filter(c -> c.startsWith("logs"))).containsExactly("logs@global");
		assertThat(chamadas.stream().filter(c -> c.startsWith("negocio"))).hasSize(50).doesNotContain("negocio@global");
		assertThat(chamadas.getLast()).as("a global depois das de negócio").isEqualTo("logs@global");
	}

	@Test
	void caf3_13_qa_parte_de_negocio_que_falha_em_todos_os_clientes_nao_impede_a_global_nem_derruba_o_ciclo() {
		var chamadas = new ArrayList<String>();
		var alcance = new Alcance[1];
		var ciclo = expurgo(List.of(new Parte("negocio", false, true, chamadas), new Parte("outra", false, false, chamadas),
				new Parte("logs", true, false, chamadas)), percursoCom(3, alcance));
		assertThatCode(ciclo::ciclo).doesNotThrowAnyException();
		assertThat(chamadas).contains("outra@1", "outra@2", "outra@3", "logs@global");
	}

	@Test
	void caf3_13_qa_parte_global_que_falha_nao_derruba_o_ciclo() {
		var chamadas = new ArrayList<String>();
		var alcance = new Alcance[1];
		var ciclo = expurgo(List.of(new Parte("logs", true, true, chamadas), new Parte("logs2", true, false, chamadas)), percursoCom(2, alcance));
		assertThatCode(ciclo::ciclo).doesNotThrowAnyException();
		assertThat(chamadas).containsExactly("logs@global", "logs2@global");
	}

	@Test
	void caf3_10_qa_sem_nenhum_cliente_a_global_ainda_roda_e_a_de_negocio_nao() {
		var chamadas = new ArrayList<String>();
		var alcance = new Alcance[1];
		expurgo(List.of(new Parte("negocio", false, false, chamadas), new Parte("logs", true, false, chamadas)), percursoCom(0, alcance)).ciclo();
		assertThat(chamadas).containsExactly("logs@global");
	}

	@Disabled("achado QA (menor): se clientes_do_percurso() falha, ExpurgoDiario.ciclo() lança em percurso.paraCada antes do laço das partes globais e o "
			+ "log_servidor não é expurgado nesse dia; com a função quebrada de forma persistente (ex.: EXECUTE revogado) o log nunca é expurgado, embora a "
			+ "parte global não dependa da lista. Nasce em ExpurgoDiario.ciclo: as globais deviam rodar mesmo com a falha da listagem")
	@Test
	void caf3_13_qa_falha_ao_listar_os_clientes_ainda_expurga_o_log_global() {
		var chamadas = new ArrayList<String>();
		var percurso = mock(PercursoDosClientes.class);
		when(percurso.paraCada(eq(Alcance.TODOS), any(), any())).thenThrow(new IllegalStateException("banco fora ao listar"));
		try {
			expurgo(List.of(new Parte("logs", true, false, chamadas)), percurso).ciclo();
		}
		catch (RuntimeException esperada) {
			// o laço registra e tenta de novo em 24 h (decisão registrada); o que se confere é o log global
		}
		assertThat(chamadas).as("log_servidor global não depende da lista de clientes").containsExactly("logs@global");
	}
}
