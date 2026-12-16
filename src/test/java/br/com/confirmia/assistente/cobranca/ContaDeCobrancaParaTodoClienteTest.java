package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.CepFalso;

/**
 * Spec AS2: o cliente criado pela equipe (sem {@code equipe.conta}) ganha a linha ao gravar os dados cadastrais (CAAS2.1), a conta que já existe só é atualizada (CAAS2.2), a ligação
 * e o link do cartão deixam de recusar com {@code dados_de_cobranca} (CAAS2.3) e o checkout nunca manda {@code items[].name} acima de 30 caracteres (CAAS2.6). Tudo pelo {@code AsaasFalso}.
 */
class ContaDeCobrancaParaTodoClienteTest extends BaseDaCobranca {

	static final CepFalso CEP = new CepFalso();

	@DynamicPropertySource
	static void cep(DynamicPropertyRegistry registro) {
		registro.add("assistente.cep.url", CEP::urlBase);
	}

	private String dados(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/dados-cadastrais";
	}

	private void gravarDados(long cliente, String nomeLegal) {
		var r = enviar("PUT", dados(cliente), tokenDaEquipe(),
				json("nome_legal", nomeLegal, "documento", "11222333000181", "email_fiscal", "fin@exemplo.com.br",
						"responsavel_telefone", "11987654321"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	private long contas(long cliente) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.conta WHERE cliente_id = ?", cliente);
	}

	@Test
	void caas2_1_cliente_da_equipe_sem_conta_ganha_a_linha_ao_gravar_os_dados() {
		var c = criarCliente("Clínica A", "a@exemplo.com.br");
		assertThat(contas(c.clienteId())).as("criado pela equipe, sem conta").isZero();
		gravarDados(c.clienteId(), "Clínica A Ltda");
		assertThat(contas(c.clienteId())).isEqualTo(1);
		assertThat(linhasNaCamada("SELECT razao_social, documento, email_cobranca FROM equipe.conta WHERE cliente_id = ?", c.clienteId()).getFirst())
				.containsEntry("razao_social", "Clínica A Ltda").containsEntry("documento", "11222333000181")
				.containsEntry("email_cobranca", "fin@exemplo.com.br");
	}

	@Test
	void caas2_2_cliente_com_conta_segue_atualizando_sem_duplicar_e_o_vazio_nao_apaga() {
		var c = clienteComConta("Clínica B", "b@exemplo.com.br");
		var r = enviar("PUT", dados(c.clienteId()), tokenDaEquipe(), json("nome_legal", "Nova Razão Ltda"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(contas(c.clienteId())).isEqualTo(1);
		assertThat(linhasNaCamada("SELECT razao_social, documento, email_cobranca FROM equipe.conta WHERE cliente_id = ?", c.clienteId()).getFirst())
				.containsEntry("razao_social", "Nova Razão Ltda").as("o vazio da versão não apaga o que a conta tem")
				.containsEntry("documento", "11.222.333/0001-81")
				.containsEntry("email_cobranca", "b@exemplo.com.br");
	}

	@Test
	void caas2_3_depois_de_gravar_os_dados_o_link_do_cartao_e_a_ligacao_nao_recusam_com_dados_de_cobranca() {
		var c = criarCliente("Clínica C", "c@exemplo.com.br");
		var d = criarCliente("Clínica D", "d@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		assinar(d.clienteId(), "2026-12-05");
		assertThat(detalhe(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas/cartao", null))).isEqualTo("dados_de_cobranca");
		gravarDados(c.clienteId(), "Clínica C Ltda");
		gravarDados(d.clienteId(), "Clínica D Ltda");
		var cartao = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas/cartao", null);
		assertThat(status(cartao)).as(texto(cartao)).isEqualTo(200);
		var ligada = naEquipe("POST", "/api/equipe/clientes/" + d.clienteId() + "/assinatura/asaas", json("forma", "cartao"));
		assertThat(status(ligada)).as(texto(ligada)).isEqualTo(200);
	}

	@Test
	void caas2_6_o_checkout_manda_o_nome_do_item_com_no_maximo_30_caracteres_para_qualquer_nome_de_plano() {
		var c = clienteComContaETelefone("Clínica E", "e@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		var comprido = "Essencial (estética) com nome bem comprido 日本";
		naCamada(j -> j.sql("UPDATE equipe.plano SET nome = ? WHERE codigo = 'estetica-essencial'").param(comprido).update());
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas/cartao", null);
		assertThat(status(r)).as("o Asaas falso recusa name > 30 como o sandbox: " + texto(r)).isEqualTo(200);
		var nome = ASAAS.pedidos("POST", "/checkouts").getFirst().json().get("items").get(0).get("name").asString();
		assertThat(nome.codePointCount(0, nome.length())).isLessThanOrEqualTo(30);
		assertThat(comprido).startsWith(nome);
	}

	@Test
	void caas2_1_ficha_incompleta_nao_cria_conta_e_a_completa_depois_cria() {
		var c = criarCliente("Clínica F", "f@exemplo.com.br");
		var r = enviar("PUT", dados(c.clienteId()), tokenDaEquipe(), json("nome_legal", "Clínica F Ltda", "documento", "11222333000181"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(contas(c.clienteId())).as("sem e-mail fiscal, sem conta").isZero();
		gravarDados(c.clienteId(), "Clínica F Ltda");
		assertThat(contas(c.clienteId())).isEqualTo(1);
	}

	@Test
	void caas2_8_sem_conta_e_com_baixa_manual_paga_informar_o_documento_pela_primeira_vez_nao_bloqueia() {
		var c = criarCliente("Clínica G", "g@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		String t = tokenDoUsuarioNoCliente(c.usuarioId());
		long assinatura = assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, pago_em, criado_em) "
				+ "VALUES (?, ?, 100, 'pix', 'pago', date '2026-11-20', now(), now())").params(assinatura, c.clienteId()).update());
		var sem = enviar("PUT", "/api/conta/dados-cadastrais", t, json("nome_legal", "Clínica G Ltda"));
		assertThat(status(sem)).as(texto(sem)).isEqualTo(200);
		assertThat(contas(c.clienteId())).as("ficha sem documento não cria conta").isZero();
		var com = enviar("PUT", "/api/conta/dados-cadastrais", t, json("tipo_pessoa", "juridica", "documento", "11222333000181"));
		assertThat(status(com)).as("1ª vez do documento não é troca: " + texto(com)).isEqualTo(200);
	}
}
