package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * O valor de um vencimento (spec A, D15b): o preço da versão e as condições que valem <b>na data do vencimento</b>. Função pura, em centavos. Preço especial substitui o preço; o desconto
 * (percentual ou em valor) abate do resultado; cortesia vigente não cobra nada (0). Condição encerrada não conta. O percentual arredonda o desconto para baixo, ao centavo (10% de
 * R$ 297,00 = R$ 29,70; 33,33% de R$ 297,00 = R$ 98,99). Desconto que zera ou passa do preço é recusado ({@link IllegalArgumentException}): para não cobrar, é cortesia.
 */
public final class ValorDaAssinatura {

	public static final String PRECO_ESPECIAL = "preco_especial";
	public static final String DESCONTO_PERCENTUAL = "desconto_percentual";
	public static final String DESCONTO_VALOR = "desconto_valor";
	public static final String TESTE_ESTENDIDO = "teste_estendido";
	public static final String CORTESIA = "cortesia";

	/** Uma condição: {@code valor} em centavos (preço especial e desconto em valor) ou em centésimos de ponto (desconto percentual); {@code fim} nulo = sem prazo. */
	public record Condicao(long id, String tipo, @Nullable Long valor, LocalDate inicio, @Nullable LocalDate fim, @Nullable LocalDate encerradaEm) {

		public boolean encerrada() {
			return encerradaEm != null;
		}

		/** Vale na data: não encerrada, já começou e não acabou. */
		public boolean valeEm(LocalDate data) {
			return encerradaEm == null && !inicio.isAfter(data) && (fim == null || !fim.isBefore(data));
		}

		/** O grupo em que só pode haver uma vigente: preço, desconto, teste estendido, cortesia. */
		public String grupo() {
			return switch (tipo) {
				case DESCONTO_PERCENTUAL, DESCONTO_VALOR -> "desconto";
				default -> tipo;
			};
		}
	}

	private ValorDaAssinatura() {
	}

	public static long calcular(long precoDaVersao, List<Condicao> condicoes, LocalDate vencimento) {
		long valor = precoDaVersao;
		for (Condicao c : condicoes) {
			if (c.valeEm(vencimento) && CORTESIA.equals(c.tipo())) {
				return 0;
			}
		}
		for (Condicao c : condicoes) {
			if (c.valeEm(vencimento) && PRECO_ESPECIAL.equals(c.tipo())) {
				valor = exigir(c);
			}
		}
		for (Condicao c : condicoes) {
			if (!c.valeEm(vencimento)) {
				continue;
			}
			if (DESCONTO_PERCENTUAL.equals(c.tipo())) {
				valor -= Math.multiplyExact(valor, exigir(c)) / 10_000;
			}
			else if (DESCONTO_VALOR.equals(c.tipo())) {
				valor -= exigir(c);
			}
		}
		if (valor <= 0) {
			throw new IllegalArgumentException("O desconto zera o valor: para não cobrar, é cortesia");
		}
		return valor;
	}

	private static long exigir(Condicao c) {
		if (c.valor() == null) {
			throw new IllegalArgumentException("Condição sem valor");
		}
		return c.valor();
	}
}
