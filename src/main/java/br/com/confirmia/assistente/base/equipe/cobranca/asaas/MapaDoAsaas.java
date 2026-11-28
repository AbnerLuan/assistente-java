package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.math.BigDecimal;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * O que o Asaas diz, traduzido para o que guardamos (spec A, D10 e D13): o status da cobrança vira o estado do {@code equipe.pagamento}, o decimal vira centavos {@code long} (conferido:
 * no máximo duas casas, positivo, sem estourar) e a forma de pagamento vira a nossa.
 */
public final class MapaDoAsaas {

	private MapaDoAsaas() {
	}

	/** O estado do pagamento para o status do Asaas; vazio se o status é desconhecido (o estado atual se mantém e o chamador avisa). */
	public static Optional<String> estadoDoPagamento(String status) {
		return Optional.ofNullable(switch (status) {
			case "PENDING", "AWAITING_RISK_ANALYSIS" -> "pendente";
			case "CONFIRMED", "RECEIVED", "RECEIVED_IN_CASH" -> "pago";
			case "OVERDUE" -> "atrasado";
			case "REFUNDED", "REFUND_REQUESTED", "REFUND_IN_PROGRESS" -> "estornado";
			case "CHARGEBACK_REQUESTED", "CHARGEBACK_DISPUTE", "AWAITING_CHARGEBACK_REVERSAL" -> "contestado";
			default -> null;
		});
	}

	public static String forma(@Nullable String billingType) {
		return switch (billingType == null ? "" : billingType) {
			case "CREDIT_CARD", "DEBIT_CARD" -> "cartao";
			case "PIX" -> "pix";
			case "BOLETO" -> "boleto";
			default -> "indefinida";
		};
	}

	/** O decimal do Asaas (duas casas ou menos: {@code 12.50}, {@code 12.5}) em centavos. {@link IllegalArgumentException} se tem mais de duas casas, é zero, negativo, não é número ou estoura {@code long}. */
	public static long centavos(JsonNode valor) {
		if (valor == null || valor.isNull() || !(valor.isNumber() || valor.isString())) {
			throw new IllegalArgumentException("Valor do Asaas ausente ou inválido");
		}
		try {
			BigDecimal decimal = valor.isNumber() ? valor.decimalValue() : new BigDecimal(valor.asString().strip());
			BigDecimal enxuto = decimal.stripTrailingZeros();
			if (enxuto.scale() > 2) {
				throw new IllegalArgumentException("Valor do Asaas com mais de duas casas");
			}
			long centavos = decimal.movePointRight(2).longValueExact();
			if (centavos <= 0) {
				throw new IllegalArgumentException("Valor do Asaas não positivo");
			}
			return centavos;
		}
		catch (ArithmeticException | NumberFormatException invalido) {
			throw new IllegalArgumentException("Valor do Asaas inválido");
		}
	}

	/** Os centavos como decimal de duas casas para o corpo do pedido ({@code 1250} vira {@code 12.50}). */
	public static BigDecimal decimal(long centavos) {
		return BigDecimal.valueOf(centavos, 2);
	}
}
