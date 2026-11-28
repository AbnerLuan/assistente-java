package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, D19, CAA.10: o responsável recebe o estado, o plano, o valor, o próximo vencimento e o histórico; outro usuário do mesmo cliente só o que a faixa precisa; um cliente nunca vê
 * o do outro; cliente sem assinatura recebe {@code {"estado": null}}; nenhum motivo interno (cortesia, baixa manual) sai.
 */
class CobrancaDoClienteTest extends BaseDaCobranca {

	private String tokenDoResponsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	@Test
	void caa10_o_responsavel_recebe_tudo_e_o_historico_sem_motivo_interno() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-20");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/pagamentos/manual",
				json("valor_centavos", MENSAL, "vencimento", "2026-11-20", "pago_em", "2026-11-19", "motivo", "MOTIVO-DA-BAIXA-SENTINELA")))).isEqualTo(201);
		hoje(2026, 11, 21);
		voltaDaRegua();
		var r = obter("/api/conta/cobranca", tokenDoResponsavel(c));
		assertThat(status(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.get("estado").asString()).isEqualTo("ativa");
		assertThat(corpo.get("plano").asString()).isEqualTo("Essencial de teste");
		assertThat(corpo.get("valor_centavos").asLong()).isEqualTo(MENSAL);
		assertThat(corpo.get("proximo_vencimento").asString()).isEqualTo("2026-12-20");
		var historico = corpo.get("historico");
		assertThat(historico).hasSize(1);
		assertThat(historico.get(0).get("valor_centavos").asLong()).isEqualTo(MENSAL);
		assertThat(historico.get(0).get("estado").asString()).isEqualTo("pago");
		assertThat(historico.get(0).get("forma").asString()).as("a baixa manual não vira motivo").isEqualTo("outra");
		assertThat(texto(r)).doesNotContain("MOTIVO-DA-BAIXA-SENTINELA").doesNotContain("manual");
	}

	@Test
	void caa10_outro_usuario_do_mesmo_cliente_recebe_so_o_que_a_faixa_precisa() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-22");
		liberarDaTrocaDeSenha(c);
		// um segundo usuário, sem a função do responsável
		long outro = criarUsuarioDoCliente(c, "recepcao@exemplo.com.br");
		var r = obter("/api/conta/cobranca", tokenDoUsuarioNoCliente(outro));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactly("estado", "teste_ate", "dias_de_atraso", "suspensao_em", "cortesia");
		assertThat(corpo(r).get("estado").asString()).isEqualTo("teste");
		assertThat(corpo(r).get("teste_ate").asString()).isEqualTo("2026-11-22");
	}

	private long criarUsuarioDoCliente(ClienteCriado c, String login) {
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(c.clienteId(),
				"INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) VALUES (" + c.clienteId()
						+ ", '" + login
						+ "', 'Recepção', '" + HASH + "', TRUE, FALSE, '2026-01-01', '2026-01-01')");
		return escalarNoCliente(c.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = '" + login + "'");
	}

	private static final String HASH = "scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=";

	@Test
	void caa10_um_cliente_nunca_recebe_a_cobranca_do_outro_e_sem_assinatura_vem_estado_nulo() {
		var a = clienteComConta("Clínica A", "a@exemplo.com.br");
		var b = clienteComConta("Clínica B", "b@exemplo.com.br");
		assinar(a.clienteId(), "2026-12-30");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + a.clienteId() + "/assinatura/condicoes",
				json("tipo", "preco_especial", "valor", 11_111, "motivo", "valor só do A")))).isEqualTo(201);
		var doB = obter("/api/conta/cobranca", tokenDoResponsavel(b));
		assertThat(status(doB)).isEqualTo(200);
		assertThat(corpo(doB).get("estado").isNull()).isTrue();
		assertThat(corpo(doB).size()).isEqualTo(1);
		var doA = obter("/api/conta/cobranca", tokenDoResponsavel(a));
		assertThat(corpo(doA).get("valor_centavos").asLong()).isEqualTo(11_111);
		assertThat(texto(doB)).doesNotContain("11111");
		assertThat(status(obter("/api/conta/cobranca", null))).isEqualTo(401);
	}

	@Test
	void a_faixa_atrasada_traz_os_dias_a_data_da_suspensao_e_o_link_da_fatura_so_para_o_responsavel() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-20");
		naCamada(j -> j.sql("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, link_fatura, criado_em) "
				+ "SELECT id, cliente_id, ?, 'cartao', 'pendente', date '2026-11-20', 'https://sandbox.asaas.test/i/pay_x', now() FROM equipe.assinatura WHERE cliente_id = ?")
				.params(MENSAL, c.clienteId()).update());
		hoje(2026, 11, 23);
		voltaDaRegua();
		var corpo = corpo(obter("/api/conta/cobranca", tokenDoResponsavel(c)));
		assertThat(corpo.get("estado").asString()).isEqualTo("atrasada");
		assertThat(corpo.get("dias_de_atraso").asInt()).isEqualTo(3);
		assertThat(corpo.get("suspensao_em").asString()).isEqualTo("2026-11-25");
		assertThat(corpo.get("link_pagamento").asString()).isEqualTo("https://sandbox.asaas.test/i/pay_x");
	}

	@Test
	void caa10_a_assinatura_semeada_de_a_nao_chega_a_b_nem_pelo_historico_nem_pelo_link() {
		var a = clienteComConta("Clínica A", "a@exemplo.com.br");
		var b = clienteComConta("Clínica B", "b@exemplo.com.br");
		assinar(a.clienteId(), "2026-12-30");
		naCamada(j -> j.sql(
				"INSERT INTO equipe.pagamento (assinatura_id, cliente_id, asaas_cobranca_id, valor_centavos, forma, estado, vencimento, link_fatura, criado_em) "
						+ "SELECT id, cliente_id, 'pay_sentinela_de_a', 98765, 'pix', 'pendente', date '2026-12-01', 'https://sandbox.asaas.test/i/SENTINELA-DE-A', now() "
						+ "FROM equipe.assinatura WHERE cliente_id = ?")
				.params(a.clienteId()).update());
		var doB = obter("/api/conta/cobranca", tokenDoResponsavel(b));
		assertThat(status(doB)).isEqualTo(200);
		assertThat(texto(doB)).isEqualTo("{\"estado\":null}").doesNotContain("SENTINELA-DE-A").doesNotContain("98765").doesNotContain("pay_sentinela_de_a");
		var doA = obter("/api/conta/cobranca", tokenDoResponsavel(a));
		assertThat(texto(doA)).contains("SENTINELA-DE-A");
	}
}
