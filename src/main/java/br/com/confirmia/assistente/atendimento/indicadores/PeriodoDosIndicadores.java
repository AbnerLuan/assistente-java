package br.com.confirmia.assistente.atendimento.indicadores;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import br.com.confirmia.assistente.base.erro.ErroInternoDoPython;
import br.com.confirmia.assistente.base.tempo.IsoDoPython;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O período dos indicadores (indicadores.py:57-96): o pedido, o anterior de mesmo tamanho e os limites do SQL. Onde o Python estoura
 * ao sair do intervalo de {@code date} (0001-01-01 a 9999-12-31), aqui é {@link ErroInternoDoPython}, o 500 (D10 da spec 15).
 */
public final class PeriodoDosIndicadores {

	public static final int PERIODO_MAX_DIAS = 90;
	public static final int PERIODO_PADRAO_DIAS = 7;
	/** Resposta que chega depois disto (contado do fim do período) não entra: a rodada fica sem resposta. */
	public static final int HORIZONTE_RESPOSTA_DIAS = 30;

	private static final LocalDate MENOR = LocalDate.of(1, 1, 1);
	private static final LocalDate MAIOR = LocalDate.of(9999, 12, 31);

	/** O texto do 422 de data e de período. */
	public static class PeriodoInvalido extends RuntimeException {

		public PeriodoInvalido(String mensagem) {
			super(mensagem, null, false, false);
		}
	}

	public record Periodo(LocalDate desde, LocalDate ate) {

		public int dias() {
			return (int) ChronoUnit.DAYS.between(desde, ate) + 1;
		}
	}

	/** O intervalo comparável com as datas ISO do banco: {@code [inicio, fim)}. */
	public record Limites(String inicio, String fim) {
	}

	private PeriodoDosIndicadores() {
	}

	private static LocalDate data(String valor, String nome) {
		if (valor == null || PythonTexto.strip(valor).isEmpty()) {
			return null;
		}
		try {
			return IsoDoPython.data(PythonTexto.strip(valor));
		}
		catch (IllegalArgumentException invalida) {
			throw new PeriodoInvalido(nome + " deve ser uma data AAAA-MM-DD");
		}
	}

	private static LocalDate somar(LocalDate data, long dias) {
		LocalDate r = data.plusDays(dias);
		if (r.isBefore(MENOR) || r.isAfter(MAIOR)) {
			throw new ErroInternoDoPython("date value out of range");
		}
		return r;
	}

	/** O período pedido; sem datas, os últimos 7 dias até {@code hoje}. */
	public static Periodo periodo(String desde, String ate, LocalDate hoje) {
		LocalDate inicio = data(desde, "desde");
		LocalDate fim = data(ate, "ate");
		if (fim == null) {
			fim = inicio == null || hoje.isAfter(inicio) ? hoje : inicio;
		}
		if (inicio == null) {
			inicio = somar(fim, -(PERIODO_PADRAO_DIAS - 1));
		}
		if (inicio.isAfter(fim)) {
			throw new PeriodoInvalido("desde deve ser igual ou anterior a ate");
		}
		if (ChronoUnit.DAYS.between(inicio, fim) + 1 > PERIODO_MAX_DIAS) {
			throw new PeriodoInvalido("o período tem no máximo " + PERIODO_MAX_DIAS + " dias");
		}
		return new Periodo(inicio, fim);
	}

	/** O período de mesmo tamanho que termina no dia antes de {@code desde}. */
	public static Periodo anterior(Periodo p) {
		int dias = p.dias();
		return new Periodo(somar(p.desde(), -dias), somar(p.desde(), -1));
	}

	/** {@code _limites}: {@code [desde 00:00, dia seguinte a ate 00:00)}. */
	public static Limites limites(Periodo p) {
		return new Limites(p.desde() + "T00:00:00", somar(p.ate(), 1) + "T00:00:00");
	}

	/**
	 * Os extremos que fazem o Python estourar no cálculo: {@code ate + 30 dias} e o dia seguinte a ele têm de caber em {@code date}
	 * (o {@code Calculo} faz {@code _limites(desde, ate + 30)}); só a saúde usa só o dia seguinte a {@code ate}.
	 */
	public static void conferirExtremos(Periodo p, boolean soSaude) {
		somar(p.ate(), soSaude ? 1 : HORIZONTE_RESPOSTA_DIAS + 1);
	}
}
