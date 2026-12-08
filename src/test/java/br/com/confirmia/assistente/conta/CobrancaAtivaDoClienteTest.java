package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec X, lote 2 (DXL2.6, CAXL2.6): {@code GET /api/conta/cobranca} diz se a cobrança está ligada no Asaas ({@code cobranca_ativa}) para quem vê o plano: o responsável e, só para ler, a
 * equipe no "Ver como". Quem não é responsável segue com o corpo de sempre.
 */
class CobrancaAtivaDoClienteTest extends BaseDaCobranca {

	private String tokenDoResponsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	private void ligadaNoAsaas(long cliente, String id) {
		naCamada(j -> j.sql("UPDATE equipe.assinatura SET asaas_assinatura_id = ? WHERE cliente_id = ?").params(id, cliente).update());
	}

	@Test
	void caxl2_6_sem_assinatura_no_asaas_a_cobranca_nao_esta_ativa() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-22");
		ligadaNoAsaas(c.clienteId(), null);
		var corpo = corpo(obter("/api/conta/cobranca", tokenDoResponsavel(c)));
		assertThat(corpo.get("estado").asString()).isEqualTo("teste");
		assertThat(corpo.get("cobranca_ativa").asBoolean()).isFalse();
		assertThat(corpo.toString()).doesNotContain("asaas");
	}

	@Test
	void caxl2_6_com_assinatura_no_asaas_a_cobranca_esta_ativa_sem_expor_o_id() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-22");
		ligadaNoAsaas(c.clienteId(), "sub_sintetica_0001");
		var r = obter("/api/conta/cobranca", tokenDoResponsavel(c));
		assertThat(corpo(r).get("cobranca_ativa").asBoolean()).isTrue();
		assertThat(texto(r)).doesNotContain("sub_sintetica_0001");
	}

	@Test
	void caxl2_6_quem_nao_e_responsavel_nao_recebe_o_campo() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-22");
		liberarDaTrocaDeSenha(c);
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(c.clienteId(),
				"INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) VALUES (" + c.clienteId()
						+ ", 'recepcao@exemplo.com.br', 'Recepção', '" + HASH + "', TRUE, FALSE, '2026-01-01', '2026-01-01')");
		long outro = escalarNoCliente(c.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = 'recepcao@exemplo.com.br'");
		var corpo = corpo(obter("/api/conta/cobranca", tokenDoUsuarioNoCliente(outro)));
		assertThat(corpo.has("cobranca_ativa")).isFalse();
		assertThat(corpo.has("plano")).isFalse();
	}

	@Test
	void caxl2_6_a_equipe_no_ver_como_le_o_que_o_responsavel_le() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-22");
		ligadaNoAsaas(c.clienteId(), null);
		String acesso = corpo(enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "ver"))).get("token")
				.asString();
		var corpo = corpo(obter("/api/conta/cobranca", acesso));
		assertThat(corpo.get("plano").asString()).isEqualTo("Essencial de teste");
		assertThat(corpo.get("valor_centavos").asLong()).isEqualTo(MENSAL);
		assertThat(corpo.get("cobranca_ativa").asBoolean()).isFalse();
	}

	private static final String HASH = "scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=";
}
