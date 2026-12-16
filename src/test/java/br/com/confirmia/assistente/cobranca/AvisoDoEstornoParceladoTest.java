package br.com.confirmia.assistente.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** Spec AS3, DAS3.6 e CAAS3.7: o estorno de um parcelamento (uma cobrança por parcela, 12 eventos) gera um aviso só à equipe; a cobrança avulsa segue com um aviso por cobrança. */
class AvisoDoEstornoParceladoTest extends BaseDaCobranca {

	@BeforeEach
	void planoComParcelamento() {
		naCamada(j -> j.sql("UPDATE equipe.plano SET anual_parcelas = 12, anual_parcela_centavos = 23700 WHERE codigo = 'estetica-essencial'").update());
	}

	private MvcResult webhook(String corpo) {
		var pedido = MockMvcRequestBuilders.post("/api/asaas/webhook").contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8))
				.header("asaas-access-token", TOKEN);
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	private void estornou(String evento, String pagamento, String cliente) {
		assertThat(status(
				webhook("{\"id\":\"" + evento + "\",\"event\":\"PAYMENT_REFUNDED\",\"dateCreated\":\"2026-11-20 10:00:00\",\"payment\":{\"id\":\"" + pagamento
						+ "\",\"customer\":\"" + cliente + "\",\"status\":\"REFUNDED\"}}")))
				.isEqualTo(200);
	}

	private List<Email> avisosDeEstorno() {
		return carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test") && e.assunto().contains("estornado")).toList();
	}

	@Test
	void caas3_7_as_12_parcelas_estornadas_geram_um_aviso_so_e_as_12_ficam_estornadas() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = corpo(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual_parcelado", "teste_ate", "2026-12-05"))).get("assinatura_id").asLong();
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		String parcelamento = escalarNaCamada(String.class, "SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ?", id);
		String cliente = ASAAS.idDoCliente();
		carteiro.zerar();
		var parcelas = ASAAS.cobrancasDoParcelamento(parcelamento);
		assertThat(parcelas).hasSize(12);
		int n = 0;
		for (var p : parcelas) {
			String pagamento = (String) p.get("id");
			ASAAS.status(pagamento, "REFUNDED");
			estornou("evt_teste_e" + n++, pagamento, cliente);
		}
		// o evento fica "tratado" na transação e o e-mail sai depois do commit: espera pelos 12 e-mails (o carteiro falso não deduplica)
		esperar("os 12 avisos entregues ao carteiro", () -> avisosDeEstorno().size() == 12);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ? AND estado = 'estornado'", id)).isEqualTo(12L);
		// o carteiro falso não deduplica: quem descarta a repetição é o provedor, pela Idempotency-Key; então vale a chave e o texto serem os mesmos nas 12
		var avisos = avisosDeEstorno();
		assertThat(avisos).extracting(Email::chaveDeIdempotencia).as("uma chave por parcelamento")
				.containsOnly("cobranca:estornado:parcelamento:" + parcelamento);
		assertThat(avisos).extracting(Email::texto).as("o mesmo texto").containsOnly(avisos.getFirst().texto());
		assertThat(avisos.getFirst().texto()).contains("parcelamento " + parcelamento);
	}

	@Test
	void caas3_7_cobranca_avulsa_estornada_continua_com_um_aviso_por_cobranca() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		String cliente = ASAAS.idDoCliente();
		carteiro.zerar();
		String a = ASAAS.cobranca(cliente, null, "REFUNDED", "2026-11-20", "10.00", "CREDIT_CARD");
		String b = ASAAS.cobranca(cliente, null, "REFUNDED", "2026-11-21", "10.00", "CREDIT_CARD");
		estornou("evt_teste_v1", a, cliente);
		estornou("evt_teste_v2", b, cliente);
		esperar("os dois avisos entregues ao carteiro", () -> avisosDeEstorno().size() == 2);
		assertThat(avisosDeEstorno()).extracting(Email::chaveDeIdempotencia).containsExactlyInAnyOrder("cobranca:estornado:" + a, "cobranca:estornado:" + b);
	}
}
