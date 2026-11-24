package br.com.confirmia.assistente.atendimento.indicadores;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import br.com.confirmia.assistente.base.tempo.FromIsoFormat;

/**
 * {@code _momento} (indicadores.py:99-107): a data do banco como hora de parede e microssegundos; nula, que não é texto ou
 * malformada é {@code null} (ignorada, sem derrubar o cálculo). O fuso, se vier, é só tirado, sem converter.
 */
public record MomentoDoBanco(LocalDateTime local, int micro) {

	public static MomentoDoBanco ler(Object valor) {
		if (!(valor instanceof String texto)) {
			return null;
		}
		try {
			FromIsoFormat.Momento m = FromIsoFormat.ler(texto);
			return new MomentoDoBanco(m.local(), m.micro());
		}
		catch (IllegalArgumentException malformada) {
			return null;
		}
	}

	LocalDate data() {
		return local.toLocalDate();
	}

	/** Para comparar e subtrair como o {@code datetime} do Python (precisão de microssegundo). */
	long emMicros() {
		return local.toEpochSecond(ZoneOffset.UTC) * 1_000_000L + micro;
	}
}
