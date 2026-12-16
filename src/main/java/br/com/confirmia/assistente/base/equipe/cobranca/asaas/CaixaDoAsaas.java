package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.RepositorioDoAsaas.Evento;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A chegada do webhook do Asaas na caixa de entrada do banco (spec A, A3, D11): a chave é o {@code id} do evento (sem ele, o hash de {@code event | payment.id (ou subscription.id) | payment.status |
 * dateCreated}), então a mesma entrega duas vezes, em sequência ou ao mesmo tempo, vira uma linha só. Grava <b>antes</b> de o receptor responder {@code 200}. O que não usamos
 * (evento que não é de cobrança, boleto visualizado, cobrança sem id) é gravado direto como {@code ignorado}, sem corpo e sem ler o Asaas. Uma duplicata de evento {@code recebido}
 * com a última tentativa mais velha que o prazo é tomada por compare-and-set (um só tratador a ganha). Falha de banco sobe: o receptor responde {@code 503} para o Asaas reentregar.
 */
@Component
@NoPerfilAtendimento
public class CaixaDoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int ID_MAXIMO = 200;
	/** O evento do Asaas que liga a assinatura do checkout (spec AS, DAS.2); o id da assinatura vai na coluna do id do objeto do evento. */
	static final String ASSINATURA_CRIADA = "SUBSCRIPTION_CREATED";

	/** O que a chegada decidiu: {@code paraTratar} é o evento que este receptor deve tratar agora (novo, ou retomado de um tratador que sumiu); {@code gravado}: houve linha nova. */
	public record Chegada(boolean valido, boolean gravado, @Nullable Evento paraTratar) {
	}

	private final RepositorioDoAsaas repositorio;
	private final ConfigDoAsaas config;

	CaixaDoAsaas(RepositorioDoAsaas repositorio, ConfigDoAsaas config) {
		this.repositorio = repositorio;
		this.config = config;
	}

	public Chegada receber(byte[] corpo) {
		String texto = new String(corpo, StandardCharsets.UTF_8);
		// O jsonb do PostgreSQL recusa U+0000 (cru ou escapado): gravar daria 503 e o Asaas reentregaria para sempre; o evento é ignorado (a conciliação cobre)
		if (texto.indexOf(0) >= 0 || texto.contains("\\u0000")) {
			LOG.warn("Webhook do Asaas com U+0000 no corpo: ignorado");
			return new Chegada(false, false, null);
		}
		JsonNode raiz;
		try {
			raiz = JSON.readTree(texto);
		}
		catch (RuntimeException naoEJson) {
			LOG.warn("Webhook do Asaas com corpo que não é JSON: ignorado");
			return new Chegada(false, false, null);
		}
		if (raiz == null || !raiz.isObject() || raiz.get("event") == null || !raiz.get("event").isString()) {
			LOG.warn("Webhook do Asaas sem o campo event: ignorado");
			return new Chegada(false, false, null);
		}
		String tipo = raiz.get("event").asString();
		JsonNode pagamento = raiz.get("payment");
		String pagamentoId = pagamento != null && pagamento.isObject() && pagamento.get("id") != null && pagamento.get("id").isString()
				? pagamento.get("id").asString() : null;
		JsonNode assinatura = raiz.get("subscription");
		String assinaturaId = ASSINATURA_CRIADA.equals(tipo) && assinatura != null && assinatura.isObject() && assinatura.get("id") != null
				&& assinatura.get("id").isString() ? assinatura.get("id").asString() : null;
		// O id do objeto do evento: a cobrança, ou a assinatura no SUBSCRIPTION_CREATED
		String objetoId = assinaturaId != null ? assinaturaId : pagamentoId;
		String eventoId = idDoEvento(raiz, tipo, pagamento, objetoId);
		boolean usamos = (tipo.startsWith("PAYMENT_") && !tipo.endsWith("_VIEWED") && pagamentoId != null) || assinaturaId != null;
		if (!usamos) {
			boolean novo = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.registrarEvento(eventoId, limitar(tipo), objetoId, "ignorado", null));
			return new Chegada(true, novo, null);
		}
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (repositorio.registrarEvento(eventoId, limitar(tipo), objetoId, "recebido", texto)) {
				return new Chegada(true, true, repositorio.evento(eventoId).orElse(null));
			}
			// A repetição: só quem toma o evento vencido o trata (compare-and-set); um recente está nas mãos de outro tratador
			var vencido = repositorio.tomar(eventoId, config.prazoDoReprocesso());
			return new Chegada(true, false, vencido.orElse(null));
		});
	}

	private static String limitar(String tipo) {
		return tipo.length() > 100 ? tipo.substring(0, 100) : tipo;
	}

	private static String idDoEvento(JsonNode raiz, String tipo, @Nullable JsonNode pagamento, @Nullable String pagamentoId) {
		JsonNode id = raiz.get("id");
		if (id != null && id.isString() && !id.asString().isBlank()) {
			String valor = id.asString();
			return valor.length() <= ID_MAXIMO ? valor : "h:" + sha256(valor);
		}
		String status = pagamento != null && pagamento.get("status") != null ? pagamento.get("status").asString() : "";
		String criado = raiz.get("dateCreated") != null ? raiz.get("dateCreated").asString() : "";
		return "h:" + sha256(tipo + "|" + (pagamentoId == null ? "" : pagamentoId) + "|" + status + "|" + criado);
	}

	static String sha256(String texto) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException impossivel) {
			throw new IllegalStateException(impossivel);
		}
	}
}
