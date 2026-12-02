package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.SP;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG1.8: "hoje", o horizonte, o expediente, os feriados e o texto são do fuso da agenda, não do da instalação. 2026-12-10T03:30Z é quinta 00:30 em São Paulo e quarta 23:30 em Manaus.
 */
class FusoDaAgendaTest {

	private static final ZoneId MANAUS = ZoneId.of("America/Manaus");
	private static final Instant AGORA = Instant.parse("2026-12-10T03:30:00Z");
	private static final String SEG_A_SEX = "{\"seg\":[[\"08:00\",\"18:00\"]],\"ter\":[[\"08:00\",\"18:00\"]],\"qua\":[[\"08:00\",\"18:00\"]],\"qui\":[[\"08:00\",\"18:00\"]],\"sex\":[[\"08:00\",\"18:00\"]]}";

	private static AgendaDeTeste agenda(String fuso, String expediente, int horizonte) {
		return agenda(fuso, expediente, horizonte, AgendaDeTeste.SP);
	}

	private static AgendaDeTeste agenda(String fuso, String expediente, int horizonte, ZoneId instalacao) {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, true, instalacao);
		t.relogio.definir(AGORA);
		var base = Agenda.padrao("Fusos", fuso, expediente);
		var salva = t.configuracao.salvarAgenda(
				new Agenda(null, base.nome(), base.fuso(), base.expedienteJson(), false, base.modoIa(), 0, horizonte, 30, 3, 3, 2, "equilibrio", 2, 720, true,
						"17:00", null, true, null, null));
		t.agendaId = salva.id();
		t.carlaId = t.recurso(Tipo.PROFISSIONAL, "Carla", 0);
		t.corteId = t.servico("Corte", 60, null, null, 0, true, t.carlaId);
		return t;
	}

	private static List<Opcao> proximos(AgendaDeTeste t) {
		return t.livres(t.corteId, AGORA, AGORA.plusSeconds(10 * 86400), 100);
	}

	@Test
	void cag1_8_agenda_em_manaus_com_a_instalacao_em_sao_paulo() {
		var t = agenda("America/Manaus", SEG_A_SEX, 1);
		var opcoes = proximos(t);
		// hoje é quarta 09/12 para a agenda (23:30): o expediente da quarta já passou; o horizonte de 1 dia termina no fim de quinta 10/12
		assertThat(opcoes).isNotEmpty();
		assertThat(opcoes).allSatisfy(o -> assertThat(o.inicio().atZone(MANAUS).toLocalDate().toString()).isEqualTo("2026-12-10"));
		assertThat(opcoes).as("sem opção na sexta").noneMatch(o -> o.inicio().atZone(MANAUS).toLocalDate().toString().equals("2026-12-11"));
		var primeira = opcoes.stream().min(java.util.Comparator.comparing(Opcao::inicio)).orElseThrow();
		assertThat(primeira.inicio()).isEqualTo(Instant.parse("2026-12-10T12:00:00Z"));
		assertThat(primeira.texto()).isEqualTo("quinta, 10/12, às 08:00");
	}

	@Test
	void os_feriados_sao_lidos_no_fuso_da_agenda() {
		var t = agenda("America/Manaus", "{\"qui\":[[\"08:00\",\"18:00\"]],\"sex\":[[\"08:00\",\"18:00\"]],\"feriados\":[\"2026-12-10\"]}", 2);
		var opcoes = proximos(t);
		assertThat(opcoes).isNotEmpty().allSatisfy(o -> assertThat(o.inicio().atZone(MANAUS).toLocalDate().toString()).isEqualTo("2026-12-11"));
		assertThat(opcoes.get(0).texto()).startsWith("sexta, 11/12");
	}

	@Test
	void caso_inverso_agenda_em_sao_paulo_hoje_ja_e_quinta() {
		var t = agenda("America/Sao_Paulo", SEG_A_SEX, 1, MANAUS);
		var opcoes = proximos(t);
		// a instalação em Manaus (quarta 23:30) não manda: para São Paulo já é quinta 10/12 (00:30): o horizonte de 1 dia vai até o fim de sexta 11/12
		assertThat(opcoes).isNotEmpty();
		assertThat(opcoes.stream().map(o -> o.inicio().atZone(SP).toLocalDate().toString()).distinct().sorted().toList()).containsExactly("2026-12-10",
				"2026-12-11");
		var primeira = opcoes.stream().min(java.util.Comparator.comparing(Opcao::inicio)).orElseThrow();
		assertThat(primeira.texto()).isEqualTo("quinta, 10/12, às 08:00");
		assertThat(primeira.inicio()).isEqualTo(Instant.parse("2026-12-10T11:00:00Z"));
	}
}
