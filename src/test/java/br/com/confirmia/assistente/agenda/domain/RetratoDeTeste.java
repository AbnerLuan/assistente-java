package br.com.confirmia.assistente.agenda.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.Bloqueado;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.RecursoDaOferta;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.Retrato;
import br.com.confirmia.assistente.agenda.domain.CandidatosDeInicio.Ocupado;

/** Monta o retrato do motor sem banco: uma agenda em America/Sao_Paulo (UTC-3), seg a sex 09:00-18:00, passo 30, serviço de 60 min. */
final class RetratoDeTeste {

	static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
	static final String SEG_A_SEX = "{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],\"sex\":[[\"09:00\",\"18:00\"]]}";

	ZoneId fuso = SP;
	String expediente = SEG_A_SEX;
	int antecedenciaMin = 120;
	int horizonteDias = 30;
	int passoMin = 30;
	String distribuicao = "equilibrio";
	int duracaoMin = 60;
	@Nullable
	Integer pausaInicioMin;
	@Nullable
	Integer pausaMin;
	int intervaloDepoisMin = 0;
	int menorServicoMin = 30;
	final List<RecursoDaOferta> recursos = new ArrayList<>();
	final List<Ocupado> ocupacoes = new ArrayList<>();
	final List<Bloqueado> bloqueios = new ArrayList<>();
	int profissionaisAtivos = 1;

	RetratoDeTeste() {
		profissional(1, "Carla", 0, null);
	}

	RetratoDeTeste profissional(long id, String nome, int ordem, @Nullable String expedienteProprio) {
		recursos.add(new RecursoDaOferta(id, Tipo.PROFISSIONAL, nome, ordem, expedienteProprio == null ? null : Expediente.de(expedienteProprio, fuso)));
		profissionaisAtivos = (int) recursos.stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).count();
		return this;
	}

	RetratoDeTeste sala(long id, String nome) {
		recursos.add(new RecursoDaOferta(id, Tipo.SALA, nome, 0, null));
		return this;
	}

	RetratoDeTeste ocupado(long recursoId, String de, String ate, int folgaMin) {
		ocupacoes.add(new Ocupado(recursoId, new Intervalo(h(de), h(ate)), folgaMin));
		return this;
	}

	RetratoDeTeste bloqueio(@Nullable Long recursoId, String de, String ate) {
		bloqueios.add(new Bloqueado(recursoId, new Intervalo(h(de), h(ate))));
		return this;
	}

	CalculoDeOfertas motor() {
		return new CalculoDeOfertas(
				new Retrato(fuso, Expediente.de(expediente, fuso), antecedenciaMin, horizonteDias, passoMin, distribuicao, duracaoMin, pausaInicioMin, pausaMin,
						intervaloDepoisMin, menorServicoMin, List.copyOf(recursos), List.copyOf(ocupacoes), List.copyOf(bloqueios), profissionaisAtivos));
	}

	/** Um horário de parede de terça 08/12/2026 em São Paulo ("10:30"), ou de outra data ("2026-12-09T10:30"). */
	static Instant h(String texto) {
		if (texto.contains("T")) {
			return java.time.LocalDateTime.parse(texto).atZone(SP).toInstant();
		}
		return LocalDate.of(2026, 12, 8).atTime(LocalTime.parse(texto)).atZone(SP).toInstant();
	}

	/** Segunda 07/12/2026, meio-dia em São Paulo: o "agora" dos casos, na véspera da terça de teste. */
	static final Instant AGORA = h("2026-12-07T12:00");
}
