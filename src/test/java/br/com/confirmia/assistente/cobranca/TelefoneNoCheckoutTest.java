package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec AS3 (DAS3.1 a DAS3.3, DAS3.6): o telefone do responsável é exigido antes de falar com o Asaas no checkout do cartão, vai só com dígitos, e o customer que já existia sem telefone é
 * atualizado antes do checkout; o estorno de um parcelamento gera um aviso só. Tudo pelo {@code AsaasFalso}.
 */
class TelefoneNoCheckoutTest extends BaseDaCobranca {

	private static String urlDaEquipe(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas/cartao";
	}

	private MvcResult pedirPeloCliente(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return enviar("POST", "/api/conta/cobranca/cartao", tokenDoUsuarioNoCliente(c.usuarioId()), (String) null);
	}

	@Test
	void caas3_1_sem_telefone_ou_com_menos_de_10_digitos_a_equipe_e_o_cliente_recebem_422_e_o_asaas_nao_recebe_nada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		var daEquipe = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(daEquipe)).isEqualTo(422);
		assertThat(detalhe(daEquipe)).isEqualTo("telefone_obrigatorio");
		var doCliente = pedirPeloCliente(c);
		assertThat(status(doCliente)).isEqualTo(422);
		assertThat(detalhe(doCliente)).isEqualTo("telefone_obrigatorio");
		assertThat(ASAAS.pedidos()).as("nenhum pedido, nem o customer").isEmpty();
		// o formulário normaliza para dígitos; um telefone curto que entrou por outra via vale como ausente
		naCamada(j -> j.sql("INSERT INTO equipe.dados_cadastrais (cliente_id, versao, responsavel_telefone, origem, alterado_por_tipo, criado_em) "
				+ "VALUES (?, 1, '119999', 'equipe', 'equipe', now())").params(c.clienteId()).update());
		assertThat(detalhe(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo("telefone_obrigatorio");
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caas3_2_com_telefone_o_customer_nasce_com_mobilePhone_so_digitos_e_o_checkout_sai() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		comTelefone(c.clienteId(), "(11) 98765-4321");
		var r = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(ASAAS.pedidos("POST", "/customers")).hasSize(1);
		assertThat(ASAAS.pedidos("POST", "/customers").getFirst().json().get("mobilePhone").asString()).isEqualTo("11987654321");
		assertThat(ASAAS.pedidos("POST", "/checkouts")).hasSize(1);
	}

	@Test
	void caas3_3_telefone_fixo_de_10_digitos_vai_em_phone_e_o_checkout_sai() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		comTelefone(c.clienteId(), "(11) 3265-4321");
		var r = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var criado = ASAAS.pedidos("POST", "/customers").getFirst().json();
		assertThat(criado.get("phone").asString()).isEqualTo("1132654321");
		assertThat(criado.has("mobilePhone")).isFalse();
	}

	@Test
	void caas3_3_customer_existente_recebe_o_fixo_em_phone_no_update_antes_do_checkout() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		comTelefone(c.clienteId(), "1132654321");
		String cliente = criarClienteSemTelefoneNoAsaas(c.clienteId());
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
		assertThat(ASAAS.pedidos("POST", "/customers/" + cliente).getFirst().json().get("phone").asString()).isEqualTo("1132654321");
	}

	@Test
	void caas3_3_customer_achado_pelo_externalReference_sem_telefone_recebe_o_update_e_o_checkout_sai() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		comTelefone(c.clienteId(), "11987654321");
		// um customer do mesmo cliente que já existe no Asaas sem telefone, sem a conta ligada a ele
		String cliente = criarClienteSemTelefoneNoAsaas(c.clienteId());
		var r = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var updates = ASAAS.pedidos("POST", "/customers/" + cliente);
		assertThat(updates).hasSize(1);
		assertThat(updates.getFirst().json().get("mobilePhone").asString()).isEqualTo("11987654321");
		assertThat(ASAAS.pedidos("POST", "/customers").stream().filter(p -> p.caminho().equals("/customers"))).as("não criou outro").isEmpty();
		assertThat(ASAAS.pedidos("POST", "/checkouts")).hasSize(1);
		assertThat(ASAAS.cliente(cliente).get("mobilePhone")).isEqualTo("11987654321");
	}

	@Test
	void caas3_4_falha_no_update_do_customer_da_502_e_nao_cria_nem_guarda_checkout() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-05");
		comTelefone(c.clienteId(), "11987654321");
		criarClienteSemTelefoneNoAsaas(c.clienteId());
		ASAAS.falharAsProximas("POST /customers", 1);
		var r = naEquipe("POST", urlDaEquipe(c.clienteId()), null);
		assertThat(status(r)).isEqualTo(502);
		assertThat(detalhe(r)).isEqualTo("asaas_indisponivel");
		assertThat(ASAAS.pedidos("POST", "/checkouts")).isEmpty();
		assertThat(linhasNaCamada("SELECT asaas_checkout_id FROM equipe.assinatura WHERE id = ?", id).getFirst().get("asaas_checkout_id")).isNull();
		// tentar de novo, com o Asaas de volta, funciona
		assertThat(status(naEquipe("POST", urlDaEquipe(c.clienteId()), null))).isEqualTo(200);
	}

	/** O cliente já existe no Asaas pelo externalReference dr-cliente-<id>, sem celular (criado antes da AS3), e a conta daqui ainda não aponta para ele. */
	private String criarClienteSemTelefoneNoAsaas(long clienteId) {
		return ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + clienteId);
	}
}
