package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, D6 e D15b, CAA.15 e CAA.34: com a régua {@code desligada} (o padrão) e o Asaas ligado, o cancelamento e a correção de valor que falharam seguem sendo repetidos: senão a
 * assinatura cancelada continuaria cobrando no Asaas.
 */
@TestPropertySource(properties = "assistente.cobranca.regua.modo=desligada")
class ReguaDesligadaComAsaasTest extends BaseDaCobranca {
	@Test
	void caa15_o_cancelamento_pendente_e_repetido_mesmo_com_a_regua_desligada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("DELETE /subscriptions", 1);
		assertThat(status(
				naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/cancelar", json("motivo", "pediu para sair", "quando", "agora"))))
				.isEqualTo(200);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		assertThat(voltaDaRegua().mudancas()).as("a régua desligada não muda estado").isZero();
		assertThat(ASAAS.pedidos("DELETE", "/subscriptions")).hasSize(2);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cancelamento_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(ASAAS.quantasAssinaturas()).isZero();
	}

	@Test
	void caa34_a_correcao_de_valor_que_falhou_e_repetida_com_a_regua_desligada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("POST /subscriptions", 1);
		assertThat(status(naEquipe("POST", "/api/equipe/planos/estetica-essencial/precos",
				json("periodicidade", "mensal", "valor_centavos", 35_000, "aplicacao", "todas_em_dias", "dias_para_existentes", 30, "motivo",
						"reajuste de teste"))))
				.isEqualTo(201);
		assertThat(escalarNaCamada(Boolean.class, "SELECT valor_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isTrue();
		voltaDaRegua();
		assertThat(escalarNaCamada(Boolean.class, "SELECT valor_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(escalarNaCamada(Long.class, "SELECT valor_no_asaas_centavos FROM equipe.assinatura WHERE id = ?", id)).isEqualTo(35_000);
	}
}
