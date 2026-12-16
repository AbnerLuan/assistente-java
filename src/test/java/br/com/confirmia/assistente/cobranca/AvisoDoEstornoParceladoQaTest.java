package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** QA da spec AS3 (DAS3.6, CAAS3.7): eventos fora de ordem e repetidos no estorno parcelado, parcelas contestadas misturadas e dois parcelamentos. */
class AvisoDoEstornoParceladoQaTest extends BaseDaCobranca {

	@BeforeEach
	void planoComParcelamento() {
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 23700 WHERE codigo = 'estetica-essencial'").update());
	}

	private MvcResult webhook(String corpo) {
		var pedido = MockMvcRequestBuilders.post("/api/asaas/webhook").contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8))
				.header("asaas-access-token", TOKEN);
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	private void evento(String id, String tipo, String pagamento, String cliente, String statusDoAsaas) {
		assertThat(status(webhook("{\"id\":\"" + id + "\",\"event\":\"" + tipo + "\",\"dateCreated\":\"2026-11-20 10:00:00\",\"payment\":{\"id\":\"" + pagamento
				+ "\",\"customer\":\""
				+ cliente + "\",\"status\":\"" + statusDoAsaas + "\"}}"))).isEqualTo(200);
	}

	private void tratados() {
		esperar("os eventos tratados", () -> escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas WHERE estado = 'recebido'") == 0L);
	}

	/** O aviso sai depois de o evento ser dado como tratado: dá um tempo para um aviso indevido aparecer. */
	private void semAvisoNovo(int esperados) {
		try {
			Thread.sleep(600);
		}
		catch (InterruptedException i) {
			Thread.currentThread().interrupt();
		}
	}

	private List<Email> avisosDeCobranca() {
		return carteiro.enviados().stream()
				.filter(e -> e.para().equals("equipe@exemplo.test") && e.chaveDeIdempotencia() != null && e.chaveDeIdempotencia().startsWith("cobranca:")
						&& (e.chaveDeIdempotencia().contains("estornado") || e.chaveDeIdempotencia().contains("contestado")))
				.toList();
	}

	private record Parcelado(long assinatura, String parcelamento, String cliente, List<Map<String, Object>> parcelas) {
	}

	private Parcelado parcelado() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = corpo(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual_parcelado", "teste_ate", "2026-12-05"))).get("assinatura_id").asLong();
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		String parcelamento = escalarNaCamada(String.class, "SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", id);
		var parcelas = ASAAS.cobrancasDoParcelamento(parcelamento);
		assertThat(parcelas).hasSize(12);
		carteiro.zerar();
		return new Parcelado(id, parcelamento, ASAAS.idDoCliente(), parcelas);
	}

	private long contar(long assinatura, String estado) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ? AND estado = ?", assinatura, estado);
	}

	@Test
	void caas3_7_qa_eventos_fora_de_ordem_e_repetidos_mantem_uma_chave_so_e_12_estornadas() {
		var p = parcelado();
		var ordem = new java.util.ArrayList<>(p.parcelas());
		java.util.Collections.reverse(ordem);
		int n = 0;
		for (var parcela : ordem) {
			ASAAS.status((String) parcela.get("id"), "REFUNDED");
		}
		// ordem invertida, cada evento entregue duas vezes (mesmo id) e uma terceira com id novo
		for (var parcela : ordem) {
			String id = (String) parcela.get("id");
			evento("evt_teste_q" + n, "PAYMENT_REFUNDED", id, p.cliente(), "REFUNDED");
			evento("evt_teste_q" + n, "PAYMENT_REFUNDED", id, p.cliente(), "REFUNDED");
			evento("evt_teste_r" + n++, "PAYMENT_REFUNDED", id, p.cliente(), "REFUNDED");
		}
		tratados();
		assertThat(contar(p.assinatura(), "estornado")).isEqualTo(12L);
		esperar("os avisos", () -> avisosDeCobranca().size() == 12);
		var avisos = avisosDeCobranca();
		assertThat(avisos).isNotEmpty();
		assertThat(avisos).extracting(Email::chaveDeIdempotencia).containsOnly("cobranca:estornado:parcelamento:" + p.parcelamento());
		assertThat(avisos.size()).as("no máximo um aviso por parcela: a repetição não gera outro").isLessThanOrEqualTo(12);
	}

	@Test
	void caas3_7_qa_evento_antigo_de_pago_chegando_depois_do_estorno_nao_desfaz_nem_reavisa() {
		var p = parcelado();
		String primeira = (String) p.parcelas().getFirst().get("id");
		ASAAS.status(primeira, "REFUNDED");
		evento("evt_teste_o1", "PAYMENT_REFUNDED", primeira, p.cliente(), "REFUNDED");
		tratados();
		esperar("o aviso do estorno", () -> avisosDeCobranca().size() == 1);
		int avisosAntes = avisosDeCobranca().size();
		// o evento de confirmação, atrasado, traz o status velho no corpo; o Asaas já diz REFUNDED
		evento("evt_teste_o2", "PAYMENT_CONFIRMED", primeira, p.cliente(), "CONFIRMED");
		tratados();
		semAvisoNovo(avisosAntes);
		assertThat(contar(p.assinatura(), "estornado")).isEqualTo(1L);
		assertThat(avisosDeCobranca()).hasSize(avisosAntes);
	}

	@Test
	void caas3_7_qa_parcelas_contestadas_e_estornadas_misturadas_cada_estado_tem_o_seu_aviso_unico_e_cada_cobranca_o_seu_estado() {
		var p = parcelado();
		int n = 0;
		for (var parcela : p.parcelas()) {
			String id = (String) parcela.get("id");
			boolean contestada = n % 2 == 0;
			ASAAS.status(id, contestada ? "CHARGEBACK_REQUESTED" : "REFUNDED");
			evento("evt_teste_m" + n++, contestada ? "PAYMENT_CHARGEBACK_REQUESTED" : "PAYMENT_REFUNDED", id, p.cliente(),
					contestada ? "CHARGEBACK_REQUESTED" : "REFUNDED");
		}
		tratados();
		esperar("os dois avisos", () -> avisosDeCobranca().stream().map(Email::chaveDeIdempotencia).distinct().count() == 2);
		assertThat(contar(p.assinatura(), "contestado")).isEqualTo(6L);
		assertThat(contar(p.assinatura(), "estornado")).isEqualTo(6L);
		var avisos = avisosDeCobranca();
		assertThat(avisos).extracting(Email::chaveDeIdempotencia).containsOnly("cobranca:contestado:parcelamento:" + p.parcelamento(),
				"cobranca:estornado:parcelamento:" + p.parcelamento());
		// o texto de cada estado diz o estado dele
		avisos.stream().filter(e -> e.chaveDeIdempotencia().contains(":contestado:"))
				.forEach(e -> assertThat(e.texto()).contains("contestado").doesNotContain("estornado"));
		avisos.stream().filter(e -> e.chaveDeIdempotencia().contains(":estornado:"))
				.forEach(e -> assertThat(e.texto()).contains("estornado").doesNotContain("contestado"));
	}

	@Test
	void caas3_7_qa_parcela_contestada_que_depois_e_estornada_gera_aviso_do_novo_estado_com_a_chave_do_novo_estado() {
		var p = parcelado();
		String id = (String) p.parcelas().getFirst().get("id");
		ASAAS.status(id, "CHARGEBACK_REQUESTED");
		evento("evt_teste_c1", "PAYMENT_CHARGEBACK_REQUESTED", id, p.cliente(), "CHARGEBACK_REQUESTED");
		tratados();
		ASAAS.status(id, "REFUNDED");
		evento("evt_teste_c2", "PAYMENT_REFUNDED", id, p.cliente(), "REFUNDED");
		tratados();
		assertThat(contar(p.assinatura(), "estornado")).isEqualTo(1L);
		esperar("os dois avisos", () -> avisosDeCobranca().size() == 2);
		assertThat(avisosDeCobranca()).extracting(Email::chaveDeIdempotencia).containsExactlyInAnyOrder("cobranca:contestado:parcelamento:" + p.parcelamento(),
				"cobranca:estornado:parcelamento:" + p.parcelamento());
	}

	@Test
	void caas3_7_qa_cobranca_avulsa_e_parcela_na_mesma_assinatura_nao_dividem_a_chave() {
		var p = parcelado();
		String avulsa = ASAAS.cobranca(p.cliente(), null, "REFUNDED", "2026-11-21", "10.00", "CREDIT_CARD");
		String parcela = (String) p.parcelas().getFirst().get("id");
		ASAAS.status(parcela, "REFUNDED");
		evento("evt_teste_a1", "PAYMENT_REFUNDED", avulsa, p.cliente(), "REFUNDED");
		evento("evt_teste_a2", "PAYMENT_REFUNDED", parcela, p.cliente(), "REFUNDED");
		tratados();
		esperar("os dois avisos", () -> avisosDeCobranca().size() >= 2);
		assertThat(avisosDeCobranca()).extracting(Email::chaveDeIdempotencia).containsExactlyInAnyOrder("cobranca:estornado:" + avulsa,
				"cobranca:estornado:parcelamento:" + p.parcelamento());
	}
}
