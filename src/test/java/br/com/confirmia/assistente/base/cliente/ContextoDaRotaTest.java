package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

/**
 * O cliente do pedido (spec F2, F2b): o que o filtro liga a partir do token vale até a rota sem sessão (login, webhook, retorno do gateway) resolver
 * o próprio cliente por fonte confiável; um cliente ligado de propósito por {@code executar} nunca é trocado.
 */
class ContextoDaRotaTest {

	private static final IdDoCliente A = new IdDoCliente(1);
	private static final IdDoCliente B = new IdDoCliente(2);

	@Test
	void a_rota_troca_o_cliente_que_o_filtro_ligou_do_token_e_volta_ao_dele_depois() {
		ContextoDoCliente.doPedido(A, () -> {
			assertThat(ContextoDoCliente.exigir()).isEqualTo(A);
			String dentro = ContextoDoCliente.naRota(B, () -> ContextoDoCliente.exigir().toString());
			assertThat(dentro).isEqualTo(B.toString());
			assertThat(ContextoDoCliente.exigir()).as("fora da rota, o do pedido").isEqualTo(A);
			return null;
		});
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}

	@Test
	void a_rota_sem_cliente_ligado_liga_o_dela() {
		assertThat(ContextoDoCliente.naRota(B, () -> ContextoDoCliente.exigir())).isEqualTo(B);
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}

	@Test
	void o_mesmo_cliente_do_pedido_e_transparente() {
		ContextoDoCliente.doPedido(A, () -> ContextoDoCliente.naRota(A, () -> assertThat(ContextoDoCliente.exigir()).isEqualTo(A)));
	}

	@Test
	void cliente_ligado_de_proposito_nao_se_troca_nem_pela_rota() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> ContextoDoCliente.naRota(B, () -> "x"))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.doPedido(A, () -> ContextoDoCliente.executar(B, () -> "x"))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.doPedido(A, () -> ContextoDoCliente.doPedido(B, () -> "x"))).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void o_trabalho_entregue_a_outra_thread_dentro_da_rota_roda_no_cliente_da_rota() throws Exception {
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			String visto = ContextoDoCliente.doPedido(A, () -> ContextoDoCliente.naRota(B, () -> executor.submit(ContextoDoCliente.propagar(
					() -> ContextoDoCliente.exigir().toString())).get()));
			assertThat(visto).isEqualTo(B.toString());
		}
	}

	@Test
	void excecao_verificada_e_nao_verificada_atravessam_sem_virar_outra_coisa() {
		assertThatThrownBy(() -> ContextoDoCliente.naRota(B, () -> {
			throw new IOException("falha de E/S");
		})).isInstanceOf(IOException.class);
		assertThatThrownBy(() -> ContextoDoCliente.doPedido(A, () -> ContextoDoCliente.naRota(B, () -> {
			throw new IllegalArgumentException("x");
		}))).isInstanceOf(IllegalArgumentException.class);
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}
}
