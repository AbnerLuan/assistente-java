package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, D15b, CAA.34: o que o Asaas cobra acompanha o cálculo. A assinatura ligada tem uma cobrança pendente (vencimento 05/12) e o {@code value} da assinatura; cada mudança de preço ou
 * condição corrige só o que diverge: a cobrança pendente pelo valor do vencimento dela, a assinatura pelo valor do próximo ciclo ainda não gerado (sem atualizar as pendentes), e nunca a
 * cobrança paga ou vencida. Repetir sem mudança não gera pedido; se o Asaas falha, a marca fica e a régua corrige.
 */
class ValorNoAsaasTest extends BaseDaCobranca {

	private static final long NOVO = 35_000;
	private long cliente;
	private long assinatura;

	private void ligado() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		cliente = c.clienteId();
		assinatura = assinar(cliente, "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		ASAAS.pedidos();
	}

	private int pedidosDeAssinatura() {
		return ASAAS.pedidos("POST", "/subscriptions/").size();
	}

	private int pedidosDeCobranca() {
		return ASAAS.pedidos("POST", "/payments/").size();
	}

	private void preco(String aplicacao, Integer dias) {
		var corpo = dias == null ? json("periodicidade", "mensal", "valor_centavos", NOVO, "aplicacao", aplicacao, "motivo", "reajuste de teste")
				: json("periodicidade", "mensal", "valor_centavos", NOVO, "aplicacao", aplicacao, "dias_para_existentes", dias, "motivo", "reajuste de teste");
		assertThat(status(naEquipe("POST", "/api/equipe/planos/estetica-essencial/precos", corpo))).isEqualTo(201);
	}

	private static java.math.BigDecimal valor(String cobranca) {
		return new java.math.BigDecimal(String.valueOf(ASAAS.cobrancaDe(cobranca).get("value")));
	}

	private String idDaPendente() {
		return ASAAS.idsDeCobrancas().getFirst();
	}

	@Test
	void novas_nao_gera_nenhum_pedido() {
		ligado();
		preco("novas", null);
		voltaDaRegua();
		assertThat(pedidosDeAssinatura()).isZero();
		assertThat(pedidosDeCobranca()).isZero();
	}

	@Test
	void reajuste_depois_do_vencimento_da_pendente_so_muda_o_value_da_assinatura_sem_atualizar_as_pendentes() {
		ligado();
		// 20/12: depois do vencimento da pendente (05/12) e antes do próximo ciclo ainda não gerado (05/01)
		preco("todas_em_dias", 30);
		assertThat(pedidosDeCobranca()).as("a cobrança pendente fica como está").isZero();
		var pedidos = ASAAS.pedidos("POST", "/subscriptions/");
		assertThat(pedidos).hasSize(1);
		assertThat(pedidos.getFirst().corpo()).contains("\"value\":350.00").contains("\"updatePendingPayments\":false");
		assertThat(valor(idDaPendente())).isEqualByComparingTo("297.00");
		assertThat(escalarNaCamada(Long.class, "SELECT valor_no_asaas_centavos FROM equipe.assinatura WHERE id = ?", assinatura)).isEqualTo(NOVO);
		voltaDaRegua();
		voltaDaRegua();
		assertThat(pedidosDeAssinatura()).as("repetir a volta sem mudança não gera pedido").isEqualTo(1);
	}

	@Test
	void reajuste_antes_do_vencimento_da_pendente_atualiza_a_cobranca_tambem() {
		ligado();
		preco("todas_em_dias", 1);
		assertThat(pedidosDeCobranca()).isEqualTo(1);
		assertThat(ASAAS.pedidos("POST", "/payments/").getFirst().corpo()).contains("\"value\":350.00");
		assertThat(valor(idDaPendente())).isEqualByComparingTo("350.00");
		assertThat(pedidosDeAssinatura()).isEqualTo(1);
		assertThat(escalarNaCamada(Long.class, "SELECT valor_centavos FROM equipe.pagamento WHERE asaas_cobranca_id = ?", idDaPendente())).isEqualTo(NOVO);
	}

	@Test
	void todas_agora_corrige_as_duas_na_primeira_volta() {
		ligado();
		preco("todas_agora", null);
		assertThat(pedidosDeCobranca()).isEqualTo(1);
		assertThat(pedidosDeAssinatura()).isEqualTo(1);
		voltaDaRegua();
		assertThat(pedidosDeCobranca() + pedidosDeAssinatura()).as("nada mais a corrigir").isEqualTo(2);
	}

	@Test
	void criar_e_encerrar_um_desconto_corrige_do_mesmo_jeito() {
		ligado();
		var r = naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura/condicoes",
				json("tipo", "desconto_valor", "valor", 1_000, "motivo", "desconto de teste"));
		assertThat(status(r)).isEqualTo(201);
		assertThat(valor(idDaPendente())).isEqualByComparingTo("287.00");
		assertThat(pedidosDeAssinatura()).isEqualTo(1);
		long condicao = corpo(r).get("condicao").get("id").asLong();
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura/condicoes/" + condicao + "/encerrar", json("motivo", "acabou"))))
				.isEqualTo(200);
		assertThat(valor(idDaPendente())).isEqualByComparingTo("297.00");
		assertThat(pedidosDeAssinatura()).isEqualTo(2);
	}

	@Test
	void a_validade_da_condicao_que_acaba_antes_do_proximo_ciclo_corrige_a_assinatura_na_volta() {
		ligado();
		// o desconto vale até 31/12: a cobrança de 05/12 sai com ele, o ciclo seguinte (05/01) já sem
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura/condicoes",
				json("tipo", "desconto_valor", "valor", 1_000, "fim", "2026-12-31", "motivo", "até o fim do ano")))).isEqualTo(201);
		assertThat(valor(idDaPendente())).isEqualByComparingTo("287.00");
		assertThat(escalarNaCamada(Long.class, "SELECT valor_no_asaas_centavos FROM equipe.assinatura WHERE id = ?", assinatura))
				.as("o próximo ciclo já sem o desconto").isEqualTo(MENSAL);
		assertThat(pedidosDeAssinatura()).as("o valor da assinatura não mudou").isZero();
	}

	@Test
	void cobranca_paga_ou_vencida_nunca_e_tocada() {
		ligado();
		String cobrancaPaga = ASAAS.cobranca(ASAAS.idDoCliente(), ASAAS.idsDeAssinaturas().getFirst(), "RECEIVED", "2026-11-05", "297.00", "CREDIT_CARD");
		ASAAS.paga(cobrancaPaga, "2026-11-05");
		String vencida = ASAAS.cobranca(ASAAS.idDoCliente(), ASAAS.idsDeAssinaturas().getFirst(), "OVERDUE", "2026-11-10", "297.00", "CREDIT_CARD");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura/asaas/sincronizar", null))).isEqualTo(200);
		preco("todas_agora", null);
		assertThat(ASAAS.pedidos("POST", "/payments/" + cobrancaPaga)).isEmpty();
		assertThat(ASAAS.pedidos("POST", "/payments/" + vencida)).isEmpty();
		assertThat(valor(vencida)).isEqualByComparingTo("297.00");
	}

	@Test
	void se_o_asaas_falhar_a_marca_fica_e_a_proxima_volta_corrige() {
		ligado();
		ASAAS.falharAsProximas("POST /subscriptions", 1);
		preco("todas_em_dias", 30);
		assertThat(escalarNaCamada(Boolean.class, "SELECT valor_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", assinatura)).isTrue();
		assertThat(escalarNaCamada(Long.class, "SELECT valor_no_asaas_centavos FROM equipe.assinatura WHERE id = ?", assinatura)).as("o valor lá não mudou")
				.isEqualTo(MENSAL);
		voltaDaRegua();
		assertThat(escalarNaCamada(Boolean.class, "SELECT valor_no_asaas_pendente FROM equipe.assinatura WHERE id = ?", assinatura)).isFalse();
		assertThat(escalarNaCamada(Long.class, "SELECT valor_no_asaas_centavos FROM equipe.assinatura WHERE id = ?", assinatura)).isEqualTo(NOVO);
		assertThat(ASAAS.pedidos("POST", "/subscriptions/")).hasSize(2);
	}
}
