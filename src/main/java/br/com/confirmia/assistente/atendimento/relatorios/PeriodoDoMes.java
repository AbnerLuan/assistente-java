package br.com.confirmia.assistente.atendimento.relatorios;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;

import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;

/**
 * O período do relatório mensal (spec R, D1): o mês civil fechado, a partir do dia seguinte ao fim do teste quando o teste cai dentro dele; mês sem nenhum dia depois
 * do teste não tem relatório. Função pura.
 */
public final class PeriodoDoMes {

	/** O teste dura 30 dias contados do início (o dia 30 é o último) quando o cliente não tem a data do fim na assinatura. */
	public static final int DIAS_DO_TESTE = 30;

	private PeriodoDoMes() {
	}

	/** O fim do teste: o da assinatura, se houver; senão o dia 30 contado do início (o início é o dia 1). */
	public static LocalDate fimDoTeste(LocalDate inicio, @org.jspecify.annotations.Nullable LocalDate fimDaAssinatura) {
		return fimDaAssinatura != null ? fimDaAssinatura : inicio.plusDays(DIAS_DO_TESTE - 1L);
	}

	/** O período do mensal de {@code mes}, ou vazio se o mês inteiro cai dentro do teste. */
	public static Optional<Periodo> periodo(YearMonth mes, LocalDate fimDoTeste) {
		LocalDate primeiro = mes.atDay(1);
		LocalDate depoisDoTeste = fimDoTeste.plusDays(1);
		LocalDate desde = depoisDoTeste.isAfter(primeiro) ? depoisDoTeste : primeiro;
		LocalDate ate = mes.atEndOfMonth();
		return desde.isAfter(ate) ? Optional.empty() : Optional.of(new Periodo(desde, ate));
	}
}
