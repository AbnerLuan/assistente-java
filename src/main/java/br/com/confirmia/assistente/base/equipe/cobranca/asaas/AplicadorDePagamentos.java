package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.AvisosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca.Mudanca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import tools.jackson.databind.JsonNode;

/**
 * Aplica no banco a cobrança <b>como o Asaas a diz agora</b> (spec A, D10): acha o cliente pela conta ({@code asaas_cliente_id}), a assinatura pela do Asaas (ou a vigente, para a
 * cobrança avulsa), grava o pagamento com o mapa de status e recalcula a assinatura (D2). Quem chama traz o {@code JsonNode} lido da API do Asaas (nunca o corpo do webhook) e já
 * está na camada da equipe, numa transação. Cobrança de cliente que não conhecemos é ignorada; só ids do Asaas vão ao log.
 */
@Component
@NoPerfilAtendimento
public class AplicadorDePagamentos {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	/** O que aconteceu: {@code mudanca} nula se a cobrança foi ignorada; o {@code aviso} diz o que a equipe precisa saber depois do commit. */
	public record Aplicado(@Nullable Mudanca mudanca, @Nullable String aviso, @Nullable String chaveDoAviso, boolean ignorado) {

		public Aplicado(@Nullable Mudanca mudanca, @Nullable String aviso, @Nullable String chaveDoAviso) {
			this(mudanca, aviso, chaveDoAviso, false);
		}
	}

	private static final Aplicado IGNORADO = new Aplicado(null, null, null, true);

	private final RepositorioDoAsaas asaas;
	private final RepositorioDaCobranca cobrancas;
	private final Cobranca cobranca;
	private final AvisosDaCobranca avisos;
	private final Clock relogio;

	AplicadorDePagamentos(RepositorioDoAsaas asaas, RepositorioDaCobranca cobrancas, Cobranca cobranca, AvisosDaCobranca avisos, Clock relogio) {
		this.asaas = asaas;
		this.cobrancas = cobrancas;
		this.cobranca = cobranca;
		this.avisos = avisos;
		this.relogio = relogio;
	}

	private static @Nullable String texto(JsonNode no, String campo) {
		JsonNode v = no.get(campo);
		return v == null || v.isNull() || !v.isValueNode() ? null : v.asString();
	}

	/** Dentro da transação e da camada da equipe. */
	public Aplicado aplicar(JsonNode pagamento) {
		String asaasId = texto(pagamento, "id");
		String cliente = texto(pagamento, "customer");
		if (asaasId == null || cliente == null) {
			LOG.warn("Cobrança do Asaas sem id ou sem cliente: ignorada");
			return IGNORADO;
		}
		var conhecido = asaas.clienteDoAsaas(cliente);
		if (conhecido.isEmpty()) {
			LOG.warn("Cobrança {} do Asaas é de um cliente que não conhecemos ({}): ignorada", asaasId, cliente);
			return IGNORADO;
		}
		long clienteId = conhecido.get();
		String doAsaas = texto(pagamento, "subscription");
		Long assinaturaId = doAsaas == null ? null : asaas.assinaturaDoAsaas(clienteId, doAsaas).orElse(null);
		if (assinaturaId == null && doAsaas == null) {
			// O anual parcelado (spec AS, DAS.4): as parcelas se ligam pelo parcelamento, não pela assinatura do Asaas
			String parcelamento = texto(pagamento, "installment");
			assinaturaId = parcelamento == null ? null : asaas.assinaturaDoParcelamento(clienteId, parcelamento).orElse(null);
			if (assinaturaId != null) {
				cobrancas.travar(assinaturaId);
			}
		}
		if (assinaturaId == null) {
			// A cobrança avulsa (o Pix de ativação, por exemplo) entra na assinatura vigente do cliente, sem a assinatura do Asaas
			assinaturaId = cobrancas.travarDoCliente(clienteId).orElse(null);
			doAsaas = null;
		}
		else if (doAsaas != null) {
			cobrancas.travar(assinaturaId);
		}
		if (assinaturaId == null) {
			LOG.warn("Cobrança {} do Asaas é de um cliente sem assinatura: ignorada", asaasId);
			return IGNORADO;
		}
		if (Boolean.parseBoolean(texto(pagamento, "deleted"))) {
			asaas.marcarCancelada(asaasId);
			return concluir(assinaturaId, "cobrança " + asaasId + " removida no Asaas", null, null);
		}
		String status = texto(pagamento, "status");
		String estadoAntes = asaas.estadoDoPagamento(asaasId).orElse(null);
		String novo = status == null ? null : MapaDoAsaas.estadoDoPagamento(status).orElse(null);
		if (novo == null) {
			LOG.warn("Cobrança {}: status desconhecido do Asaas ({}); o estado se mantém", asaasId, status);
		}
		LocalDate vencimento;
		try {
			vencimento = LocalDate.parse(texto(pagamento, "dueDate"));
		}
		catch (DateTimeParseException | NullPointerException invalido) {
			throw new IllegalArgumentException("Cobrança " + asaasId + " do Asaas sem vencimento válido");
		}
		String link = texto(pagamento, "invoiceUrl");
		var linha = new RepositorioDoAsaas.Cobranca(asaasId, doAsaas, MapaDoAsaas.centavos(pagamento.get("value")),
				MapaDoAsaas.forma(texto(pagamento, "billingType")), novo,
				status == null ? "?" : status, vencimento, pagoEm(pagamento), link != null && link.startsWith("https://") ? link : null);
		var antes = asaas.guardada(asaasId);
		asaas.gravarCobranca(assinaturaId, clienteId, linha);
		String estadoDepois = asaas.estadoDoPagamento(asaasId).orElse("pendente");
		if ("cartao".equals(linha.forma()) && "pago".equals(estadoDepois)) {
			confirmarCartao(assinaturaId);
		}
		String aviso = null;
		String chave = null;
		if (!estadoDepois.equals(estadoAntes) && ("estornado".equals(estadoDepois) || "contestado".equals(estadoDepois))) {
			String parcelamento = texto(pagamento, "installment");
			if (parcelamento == null) {
				aviso = "A cobrança " + asaasId + " da assinatura " + assinaturaId + " (cliente " + clienteId + ") ficou " + estadoDepois
						+ ". Nada foi suspenso: decida o que fazer.";
				chave = estadoDepois + ":" + asaasId;
			}
			else {
				// DAS3.6: o parcelamento inteiro é estornado de uma vez (uma cobrança por parcela): um aviso só. A chave e o texto são os mesmos em todas as parcelas, então o provedor de e-mail (Idempotency-Key) descarta as repetições
				// Texto fixo e idêntico entre as parcelas (a Idempotency-Key do provedor só descarta a repetição se o corpo for o mesmo) e neutro: não afirma que todo o parcelamento foi atingido
				aviso = "Uma ou mais parcelas do parcelamento " + parcelamento + " (assinatura " + assinaturaId + ", cliente " + clienteId + ") ficaram "
						+ estadoDepois
						+ ". Confira no Asaas quais parcelas e decida o que fazer; nada foi suspenso. Outras parcelas do mesmo parcelamento nas próximas 24 h não geram outro aviso.";
				chave = estadoDepois + ":parcelamento:" + parcelamento;
			}
		}
		if (aviso == null && "pago".equals(estadoDepois) && !"pago".equals(estadoAntes)) {
			var fatos = cobrancas.fatos(clienteId);
			if (fatos != null && "cancelada".equals(fatos.assinatura().estado())) {
				// D7: o pagamento de uma assinatura cancelada é registrado, não reativa nada, e a equipe decide (assinatura nova)
				aviso = "A cobrança " + asaasId + " foi paga, mas a assinatura " + assinaturaId + " (cliente " + clienteId
						+ ") está cancelada. Decida se cria uma assinatura nova.";
				chave = "pago-cancelada:" + asaasId;
			}
		}
		var depois = asaas.guardada(asaasId);
		if (aviso == null && antes.isPresent() && depois.isPresent() && antes.get().equals(depois.get())) {
			// Nada mudou no Asaas desde a última leitura (a conciliação diária lê tudo): sem recálculo, para a passagem do tempo ficar só com a régua
			return new Aplicado(null, null, null, false);
		}
		return concluir(assinaturaId, "cobrança " + asaasId + ": " + estadoDepois, aviso, chave);
	}

	/** O cartão da assinatura foi confirmado pelo Asaas (um pagamento no cartão pago): a A4 exige isto antes de aprovar o cadastro. */
	public void confirmarCartao(long assinaturaId) {
		asaas.confirmarCartao(assinaturaId);
	}

	private Aplicado concluir(long assinaturaId, String motivo, @Nullable String aviso, @Nullable String chave) {
		return new Aplicado(cobranca.recalcular(assinaturaId, "asaas", null, motivo), aviso, chave);
	}

	private @Nullable OffsetDateTime pagoEm(JsonNode pagamento) {
		String data = texto(pagamento, "clientPaymentDate");
		if (data == null) {
			data = texto(pagamento, "paymentDate");
		}
		if (data == null) {
			return null;
		}
		try {
			return LocalDate.parse(data).atStartOfDay(relogio.getZone()).toOffsetDateTime();
		}
		catch (DateTimeParseException invalida) {
			return null;
		}
	}

	/** O que vem depois do commit: o aviso de estorno ou contestação e o que a transição pede ({@link Cobranca#depois}). */
	public void depois(Aplicado aplicado) {
		if (aplicado.mudanca() != null) {
			cobranca.depois(aplicado.mudanca(), null, "POST", "asaas");
		}
		if (aplicado.aviso() != null && aplicado.chaveDoAviso() != null) {
			avisos.aEquipe(aplicado.chaveDoAviso(), "Deu Retorno: cobrança " + aplicado.chaveDoAviso().substring(0, aplicado.chaveDoAviso().indexOf(':')),
					"Estorno ou contestação",
					aplicado.aviso());
		}
	}
}
