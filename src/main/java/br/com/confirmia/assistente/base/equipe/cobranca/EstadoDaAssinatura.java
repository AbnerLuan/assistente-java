package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * O estado da assinatura calculado dos fatos, sem empilhar transição (spec A, D2): o teste, a cortesia, as cobranças e os vencimentos, a suspensão manual e o cancelamento. Função pura:
 * o mesmo conjunto de fatos dá o mesmo estado em qualquer ordem em que eles chegaram (webhook repetido, fora de ordem, ação da equipe por cima, duas instâncias). "Hoje" é a data
 * no fuso da instalação, que quem chama tira do {@code Clock}.
 */
public final class EstadoDaAssinatura {

	/** Os estados da assinatura (o {@code CHECK} da V12). */
	public enum Estado {
		TESTE("teste"), ATIVA("ativa"), ATRASADA("atrasada"), SUSPENSA("suspensa"), CANCELADA("cancelada");

		private final String valor;

		Estado(String valor) {
			this.valor = valor;
		}

		public String valor() {
			return valor;
		}

		public static Estado de(String valor) {
			for (Estado e : values()) {
				if (e.valor.equals(valor)) {
					return e;
				}
			}
			throw new IllegalArgumentException("Estado de assinatura desconhecido");
		}
	}

	/** Uma cobrança (parcela): o estado dela ({@code equipe.pagamento.estado}) e o vencimento. */
	public record Parcela(String estado, LocalDate vencimento) {
	}

	/** Os dias de atraso em que a assinatura é suspensa e cancelada (configuração, ADR-010). */
	public record Regras(int diasParaSuspender, int diasParaCancelar) {
	}

	/**
	 * Os fatos. {@code fimDoTeste}: o maior entre o {@code teste_ate} e o fim de um teste estendido vigente. {@code ultimoDiaGratis}: o último dia sem cobrança (o fim do teste ou o da
	 * última cortesia, o que for maior; a cortesia encerrada vale até o dia em que foi encerrada). {@code cortesiaVigente}: a condição cortesia vale hoje. {@code contaDeTeste}: a equipe marcou a
	 * conta como teste (spec X, lote 6): o estado é sempre {@code teste}, salvo cancelada ou suspensa pela equipe.
	 */
	public record Entrada(boolean canceladaGravada, @Nullable LocalDate cancelarEm, boolean suspensaPelaEquipe, @Nullable LocalDate fimDoTeste,
			boolean cortesiaVigente,
			@Nullable LocalDate ultimoDiaGratis, List<Parcela> cobrancas, boolean contaDeTeste) {

		/** Sem a marca de conta de teste (a conta comum). */
		public Entrada(boolean canceladaGravada, @Nullable LocalDate cancelarEm, boolean suspensaPelaEquipe, @Nullable LocalDate fimDoTeste,
				boolean cortesiaVigente,
				@Nullable LocalDate ultimoDiaGratis, List<Parcela> cobrancas) {
			this(canceladaGravada, cancelarEm, suspensaPelaEquipe, fimDoTeste, cortesiaVigente, ultimoDiaGratis, cobrancas, false);
		}
	}

	/** O estado e os dias de atraso (0 sem atraso). */
	public record Resultado(Estado estado, int diasDeAtraso) {
	}

	private EstadoDaAssinatura() {
	}

	public static Resultado calcular(Entrada fatos, LocalDate hoje, Regras regras) {
		if (fatos.canceladaGravada() || (fatos.cancelarEm() != null && !fatos.cancelarEm().isAfter(hoje))) {
			return new Resultado(Estado.CANCELADA, 0);
		}
		if (fatos.suspensaPelaEquipe()) {
			return new Resultado(Estado.SUSPENSA, 0);
		}
		if (fatos.contaDeTeste()) {
			// X20: a conta de teste não vence nem atrasa: o período de teste não corre (cancelada e suspensa pela equipe, acima, continuam valendo)
			return new Resultado(Estado.TESTE, 0);
		}
		boolean noTeste = fatos.fimDoTeste() != null && !hoje.isAfter(fatos.fimDoTeste());
		if (fatos.cortesiaVigente()) {
			return new Resultado(noTeste ? Estado.TESTE : Estado.ATIVA, 0);
		}
		LocalDate maisAntigo = vencimentoEmAbertoMaisAntigo(fatos, hoje);
		int atraso = maisAntigo == null ? 0 : (int) ChronoUnit.DAYS.between(maisAntigo, hoje);
		if (atraso >= regras.diasParaCancelar()) {
			return new Resultado(Estado.CANCELADA, atraso);
		}
		if (atraso >= regras.diasParaSuspender()) {
			return new Resultado(Estado.SUSPENSA, atraso);
		}
		if (atraso >= 1) {
			return new Resultado(Estado.ATRASADA, atraso);
		}
		return new Resultado(noTeste ? Estado.TESTE : Estado.ATIVA, 0);
	}

	/**
	 * O menor vencimento em aberto e vencido: o de cada cobrança {@code pendente} ou {@code atrasado} anterior a hoje e, se o período grátis acabou sem nenhuma cobrança (nem paga, nem em
	 * aberto, nem estornada ou contestada: essas a equipe decide, D17), o último dia grátis.
	 */
	static @Nullable LocalDate vencimentoEmAbertoMaisAntigo(Entrada fatos, LocalDate hoje) {
		LocalDate mais = null;
		boolean temCobranca = false;
		for (Parcela c : fatos.cobrancas()) {
			String estado = c.estado();
			if (!"cancelado".equals(estado)) {
				temCobranca = true;
			}
			if (("pendente".equals(estado) || "atrasado".equals(estado)) && c.vencimento().isBefore(hoje) && (mais == null || c.vencimento().isBefore(mais))) {
				mais = c.vencimento();
			}
		}
		LocalDate gratis = fatos.ultimoDiaGratis();
		if (!temCobranca && gratis != null && gratis.isBefore(hoje) && (mais == null || gratis.isBefore(mais))) {
			mais = gratis;
		}
		return mais;
	}
}
