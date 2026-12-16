package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/** QA da spec AS3 (DAS3.1 a DAS3.4): ataques ao telefone do checkout do cartão: máscara, +55, unicode, limites de 9 e 10 dígitos, versões, concorrência e Asaas fora do ar. */
class TelefoneNoCheckoutQaTest extends BaseDaCobranca {

	private static String urlDaEquipe(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/assinatura/asaas/cartao";
	}

	private void versao(long cliente, int versao, String telefone) {
		naCamada(j -> j.sql("INSERT INTO equipe.dados_cadastrais (cliente_id, versao, responsavel_telefone, origem, alterado_por_tipo, criado_em) "
				+ "VALUES (?, ?, ?, 'equipe', 'equipe', now())").params(cliente, versao, telefone).update());
	}

	private ClienteCriado clienteAssinado() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		return c;
	}

	private MvcResult pelaEquipe(ClienteCriado c) {
		return naEquipe("POST", urlDaEquipe(c.clienteId()), null);
	}

	private MvcResult pelo(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return enviar("POST", "/api/conta/cobranca/cartao", tokenDoUsuarioNoCliente(c.usuarioId()), (String) null);
	}

	private String celularDoCustomerCriado() {
		return telefoneDoCustomerCriado("mobilePhone");
	}

	private String telefoneDoCustomerCriado(String campo) {
		var criacoes = ASAAS.pedidos("POST", "/customers").stream().filter(p -> p.caminho().equals("/customers")).toList();
		assertThat(criacoes).hasSize(1);
		return criacoes.getFirst().json().get(campo).asString();
	}

	@Test
	void caas3_3_qa_telefone_com_mais55_e_mascara_vai_ao_asaas_sem_o_codigo_do_pais() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "+55 (11) 98765-4321");
		var r = pelaEquipe(c);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(celularDoCustomerCriado()).as("DAS3.3: sem +55, só DDD + número").isEqualTo("11987654321");
	}

	@Test
	void caas3_3_qa_telefone_55_colado_sem_mais_com_13_digitos_tambem_perde_o_codigo_do_pais() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "5511987654321");
		var r = pelaEquipe(c);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(celularDoCustomerCriado()).isEqualTo("11987654321");
	}

	@Test
	void caas3_1_qa_nove_digitos_e_recusado_sem_tocar_no_asaas() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "987654321");
		assertThat(detalhe(pelaEquipe(c))).isEqualTo("telefone_obrigatorio");
		assertThat(detalhe(pelo(c))).isEqualTo("telefone_obrigatorio");
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caas3_2_qa_exatamente_dez_digitos_com_mascara_e_espacos_e_aceito() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "  (11)\t3265 - 4321 ");
		var r = pelaEquipe(c);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(telefoneDoCustomerCriado("phone")).as("volta 3: 10 dígitos são fixo e vão em phone").isEqualTo("1132654321");
	}

	@Test
	void caas3_1_qa_so_espacos_letras_ou_digitos_unicode_nao_valem_como_telefone() {
		for (String tel : new String[]{"   ", "", "onze nove oito sete", "１１９８７６５４３２１", "١١٩٨٧٦٥٤٣٢١", "11 9876-ABCD",
				"‮11987654321".replace("11987654321", "abc")}) {
			var c = clienteComConta("Clínica " + Math.abs(tel.hashCode()), "u" + Math.abs(tel.hashCode()) + "@exemplo.com.br");
			assinar(c.clienteId(), "2026-12-05");
			versao(c.clienteId(), 1, tel);
			var r = pelaEquipe(c);
			assertThat(status(r)).as("telefone [" + tel + "]: " + texto(r)).isEqualTo(422);
			assertThat(detalhe(r)).isEqualTo("telefone_obrigatorio");
		}
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caas3_1_qa_telefone_nulo_na_versao_vigente_e_422() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, null);
		assertThat(detalhe(pelaEquipe(c))).isEqualTo("telefone_obrigatorio");
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caas3_1_qa_vale_a_versao_vigente_nao_a_antiga_com_telefone() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "11987654321");
		versao(c.clienteId(), 2, null);
		var r = pelaEquipe(c);
		assertThat(status(r)).as("a v2 vigente não tem telefone: " + texto(r)).isEqualTo(422);
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void caas3_1_qa_vale_a_versao_vigente_nova_com_telefone_apesar_da_antiga_sem() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, null);
		versao(c.clienteId(), 2, "11987654321");
		var r = pelaEquipe(c);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	@Test
	void caas3_1_qa_cliente_com_customer_ja_existente_e_sem_telefone_na_ficha_nao_gera_nenhum_pedido_ao_asaas() {
		var c = clienteAssinado();
		ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + c.clienteId());
		var r = pelo(c);
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("telefone_obrigatorio");
		assertThat(ASAAS.pedidos()).as("nem leitura nem update").isEmpty();
	}

	@Test
	void caas3_3_qa_pedido_do_proprio_cliente_com_customer_existente_sem_telefone_atualiza_e_gera_o_link() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "11987654321");
		String cus = ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + c.clienteId());
		var r = pelo(c);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(ASAAS.pedidos("POST", "/customers/" + cus)).hasSize(1);
		assertThat(ASAAS.pedidos("POST", "/checkouts")).hasSize(1);
	}

	@Test
	void caas3_3_qa_customer_ja_com_telefone_no_asaas_e_o_checkout_repetido_nao_sao_atualizados_de_novo_depois_do_link() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "11987654321");
		var primeira = pelaEquipe(c);
		assertThat(status(primeira)).as(texto(primeira)).isEqualTo(200);
		int posts = ASAAS.pedidos("POST", "/").size();
		var segunda = pelaEquipe(c);
		assertThat(status(segunda)).isEqualTo(200);
		assertThat(corpo(segunda).get("link").asString()).isEqualTo(corpo(primeira).get("link").asString());
		assertThat(ASAAS.pedidos("POST", "/checkouts")).hasSize(1);
		assertThat(ASAAS.pedidos("POST", "/").size()).as("o link vigente não reenvia nada ao Asaas").isEqualTo(posts);
	}

	@Test
	void caas3_3_qa_dois_pedidos_simultaneos_com_customer_existente_sem_telefone_dao_um_checkout_e_no_maximo_um_update() throws Exception {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "11987654321");
		String cus = ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + c.clienteId());
		String daEquipe = tokenDaEquipe();
		liberarDaTrocaDeSenha(c);
		String doCliente = tokenDoUsuarioNoCliente(c.usuarioId());
		ASAAS.demorarDepoisDeProcessar("POST /customers/" + cus, 400);
		List<Callable<MvcResult>> tarefas = List.of(
				() -> enviar("POST", urlDaEquipe(c.clienteId()), daEquipe, (String) null),
				() -> enviar("POST", "/api/conta/cobranca/cartao", doCliente, (String) null),
				() -> enviar("POST", urlDaEquipe(c.clienteId()), daEquipe, (String) null));
		var largada = new CountDownLatch(1);
		var executor = Executors.newFixedThreadPool(tarefas.size());
		var resultados = new ArrayList<MvcResult>();
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<MvcResult>>();
			for (var t : tarefas) {
				futuros.add(executor.submit(() -> {
					largada.await();
					return t.call();
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				resultados.add(f.get());
			}
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(resultados).allSatisfy(r -> assertThat(status(r)).as(texto(r)).isIn(200, 409));
		resultados.stream().filter(r -> status(r) == 409).forEach(r -> assertThat(detalhe(r)).isEqualTo("ligacao_em_curso"));
		assertThat(resultados.stream().filter(r -> status(r) == 200)).isNotEmpty();
		assertThat(ASAAS.pedidos("POST", "/checkouts")).as("um checkout só").hasSize(1);
		var updates = ASAAS.pedidos("POST", "/customers/" + cus);
		assertThat(updates.size()).as("no máximo um update do customer").isLessThanOrEqualTo(1);
		updates.forEach(u -> assertThat(u.json().get("mobilePhone").asString()).isEqualTo("11987654321"));
		assertThat(ASAAS.quantosClientes()).isEqualTo(1);
		assertThat(ASAAS.cliente(cus).get("mobilePhone")).isEqualTo("11987654321");
	}

	@Test
	void caas3_4_qa_asaas_recusando_o_update_com_400_da_502_pelas_duas_rotas_sem_checkout() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "11987654321");
		long assinatura = escalarNaCamada(Long.class, "SELECT id FROM equipe.assinatura WHERE cliente_id = ?", c.clienteId());
		String cus = ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + c.clienteId());
		ASAAS.falharAsProximas("POST /customers", 5);
		var daEquipe = pelaEquipe(c);
		var doCliente = pelo(c);
		assertThat(status(daEquipe)).isEqualTo(502);
		assertThat(detalhe(daEquipe)).isEqualTo("asaas_indisponivel");
		assertThat(status(doCliente)).isEqualTo(502);
		assertThat(detalhe(doCliente)).isEqualTo("asaas_indisponivel");
		assertThat(ASAAS.pedidos("POST", "/checkouts")).isEmpty();
		assertThat(ASAAS.cliente(cus).get("mobilePhone")).isNull();
		assertThat(escalarNaCamada(Boolean.class,
				"SELECT asaas_checkout_id IS NULL AND checkout_link IS NULL AND ligando_desde IS NULL FROM equipe.assinatura WHERE id = ?",
				assinatura)).as("sem link e sem marca de ligação presa").isTrue();
	}

	@Test
	void caas3_6_qa_o_400_do_asaas_com_nome_acentuado_ecoado_nao_vaza_na_resposta_da_api() {
		var c = clienteAssinado();
		versao(c.clienteId(), 1, "11987654321");
		ASAAS.responderSempreCom(400,
				"{\"errors\":[{\"code\":\"invalid_object\",\"description\":\"O nome Clínica A Ltda a@exemplo.com.br 11222333000181 é inválido\"}]}");
		var r = pelaEquipe(c);
		assertThat(status(r)).isIn(502, 422);
		assertThat(texto(r)).doesNotContain("Clínica A").doesNotContain("exemplo.com.br").doesNotContain("11222333000181").doesNotContain("description");
		var d = pelo(c);
		assertThat(texto(d)).doesNotContain("Clínica A").doesNotContain("exemplo.com.br").doesNotContain("11222333000181");
	}
}
