package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ConciliacaoDoAsaas;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec A, D5: em {@code simulacao} a régua não chama o Asaas para mudar nada, e a conciliação não suspende pela passagem do tempo.
 */
@TestPropertySource(properties = "assistente.cobranca.regua.modo=simulacao")
class ReguaEmSimulacaoComAsaasTest extends BaseDaCobranca {
	@Test
	void a_simulacao_nao_chama_o_asaas_para_mudar_nada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("DELETE /subscriptions", 1);
		assertThat(status(
				naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "agora"))))
				.isEqualTo(200);
		int pedidos = ASAAS.pedidos().size();
		voltaDaRegua();
		assertThat(ASAAS.pedidos()).as("a simulação não faz nenhum pedido ao Asaas").hasSize(pedidos);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isTrue();
	}

	@Autowired
	private ConciliacaoDoAsaas conciliacao;

	@Test
	void a_conciliacao_nao_suspende_pela_passagem_do_tempo_na_simulacao() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		hoje(2026, 12, 10);
		assertThat(ForaDoContexto.chamar(() -> conciliacao.conciliar())).isZero();
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		assertThat(estadoDaAssinatura(id)).as("quem muda estado pelo tempo é só a régua, e em simulação ela não grava").isEqualTo("teste");
	}
}
