package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec AS, CAAS.6: sem o Asaas ligado (os beans do checkout e da ligação não existem) as duas rotas do cartão respondem 404 no perfil ATENDIMENTO, e nada sai para o Asaas.
 */
@TestPropertySource(properties = {"assistente.cobranca.asaas.ativo=false", "assistente.cobranca.webhook.ativo=false"})
class CartaoSemAsaasTest extends BaseDaCobranca {

	@Test
	void caas6_sem_o_asaas_as_rotas_do_cartao_da_equipe_e_do_cliente_dao_404() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		liberarDaTrocaDeSenha(c);
		var daEquipe = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas/cartao", null);
		assertThat(status(daEquipe)).isEqualTo(404);
		var doCliente = enviar("POST", "/api/conta/cobranca/cartao", tokenDoUsuarioNoCliente(c.usuarioId()), (String) null);
		assertThat(status(doCliente)).isEqualTo(404);
		assertThat(ASAAS.pedidos()).isEmpty();
	}
}
