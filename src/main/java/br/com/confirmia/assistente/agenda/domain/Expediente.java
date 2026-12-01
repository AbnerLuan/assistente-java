package br.com.confirmia.assistente.agenda.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;

/**
 * O expediente de uma agenda ou de um recurso: o formato do {@code horario_json} (dias, faixas e feriados) lido no fuso dado. Faixas encostadas do mesmo dia ({@code 08:00-12:00} e
 * {@code 12:00-18:00}) contam como uma só; o feriado zera o dia. Sem Spring: a validação é a de {@link HorarioSemanal}.
 */
public final class Expediente {

	private final Map<String, Object> horario;
	private final ZoneId fuso;

	private Expediente(Map<String, Object> horario, ZoneId fuso) {
		this.horario = horario;
		this.fuso = fuso;
	}

	/** O expediente do JSON (valida e normaliza); {@link HorarioSemanal.HorarioInvalido} se for inválido. */
	public static Expediente de(String json, ZoneId fuso) {
		Object lido = JsonDoPythonLido.ler(json == null || json.isBlank() ? "{}" : json);
		return new Expediente(HorarioSemanal.validarHorario(lido), fuso);
	}

	public ZoneId fuso() {
		return fuso;
	}

	/** Alguma faixa em algum dia da semana? */
	public boolean temFaixa() {
		for (int d = 0; d < HorarioSemanal.DIAS.size(); d++) {
			if (!HorarioSemanal.faixasDoDia(horario, d).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	/** As faixas do dia local, em ordem e com as encostadas unidas; vazio em feriado. */
	public List<Intervalo> faixasDoDia(LocalDate dia) {
		if (HorarioSemanal.feriadosDe(horario).contains(dia.toString())) {
			return List.of();
		}
		var unidas = new ArrayList<LocalTime[]>();
		for (List<String> faixa : HorarioSemanal.faixasDoDia(horario, dia.getDayOfWeek().getValue() - 1)) {
			LocalTime inicio = LocalTime.parse(faixa.get(0));
			LocalTime fim = LocalTime.parse(faixa.get(1));
			if (!unidas.isEmpty() && unidas.get(unidas.size() - 1)[1].equals(inicio)) {
				unidas.get(unidas.size() - 1)[1] = fim;
			}
			else {
				unidas.add(new LocalTime[]{inicio, fim});
			}
		}
		var saida = new ArrayList<Intervalo>();
		for (LocalTime[] f : unidas) {
			saida.add(new Intervalo(dia.atTime(f[0]).atZone(fuso).toInstant(), dia.atTime(f[1]).atZone(fuso).toInstant()));
		}
		return saida;
	}

	/** O intervalo cabe inteiro numa faixa do dia local do início? */
	public boolean cabe(Intervalo intervalo) {
		LocalDate dia = intervalo.inicio().atZone(fuso).toLocalDate();
		for (Intervalo faixa : faixasDoDia(dia)) {
			if (faixa.contem(intervalo)) {
				return true;
			}
		}
		return false;
	}

	/** A faixa do dia local que contém o intervalo, se houver. */
	public java.util.Optional<Intervalo> faixaQueContem(Intervalo intervalo) {
		LocalDate dia = intervalo.inicio().atZone(fuso).toLocalDate();
		return faixasDoDia(dia).stream().filter(f -> f.contem(intervalo)).findFirst();
	}
}
