package br.com.confirmia.assistente.agenda.domain;

import static br.com.confirmia.assistente.agenda.domain.RetratoDeTeste.AGORA;
import static br.com.confirmia.assistente.agenda.domain.RetratoDeTeste.h;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.Tipo;

/** CAG1.3 (unidade, sem banco): o que o motor nunca oferece e o que exige de cada tipo de recurso. */
class MotorDeHorariosCasosTest {

	private static final Instant TERCA_0000 = h("08:00");
	private static final Instant QUARTA_0000 = h("2026-12-09T00:00");

	private static List<Opcao> terca(RetratoDeTeste t) {
		return t.motor().calcular(AGORA, TERCA_0000, QUARTA_0000, null, null, 50);
	}

	private static List<Instant> inicios(List<Opcao> opcoes) {
		return opcoes.stream().map(Opcao::inicio).toList();
	}

	@Test
	void dia_vazio_a_grade_do_expediente_e_so_dentro_dele() {
		var opcoes = terca(new RetratoDeTeste());
		assertThat(opcoes).isNotEmpty();
		assertThat(opcoes).allSatisfy(o -> {
			assertThat(o.inicio()).isAfterOrEqualTo(h("09:00"));
			assertThat(o.fim()).isBeforeOrEqualTo(h("18:00"));
		});
		assertThat(inicios(opcoes)).contains(h("09:00"), h("17:00")).doesNotContain(h("17:30"), h("08:30"));
	}

	@Test
	void expediente_do_recurso_limita_alem_do_da_agenda() {
		var t = new RetratoDeTeste();
		t.recursos.clear();
		t.profissional(1, "Carla", 0, "{\"ter\":[[\"13:00\",\"17:00\"]]}");
		assertThat(inicios(terca(t))).isNotEmpty().allSatisfy(i -> {
			assertThat(i).isAfterOrEqualTo(h("13:00"));
			assertThat(i.plusSeconds(3600)).isBeforeOrEqualTo(h("17:00"));
		});
	}

	@Test
	void feriado_zera_o_dia() {
		var t = new RetratoDeTeste();
		t.expediente = "{\"ter\":[[\"09:00\",\"18:00\"]],\"feriados\":[\"2026-12-08\"]}";
		assertThat(terca(t)).isEmpty();
	}

	@Test
	void bloqueio_da_agenda_e_do_recurso_tiram_os_horarios_que_o_tocam() {
		var daAgenda = new RetratoDeTeste().bloqueio(null, "10:00", "12:00");
		assertThat(inicios(terca(daAgenda))).doesNotContain(h("09:30"), h("10:00"), h("11:00"), h("11:30")).contains(h("09:00"), h("12:00"));
		var doRecurso = new RetratoDeTeste().bloqueio(1L, "10:00", "12:00");
		assertThat(inicios(terca(doRecurso))).doesNotContain(h("10:00"), h("11:00")).contains(h("12:00"));
		var outroLivre = new RetratoDeTeste().profissional(2, "Bia", 1, null).bloqueio(1L, "10:00", "12:00");
		assertThat(inicios(terca(outroLivre))).as("a outra profissional segue livre").contains(h("10:00"), h("11:00"));
	}

	@Test
	void antecedencia_minima_e_contada_a_partir_do_agora() {
		var t = new RetratoDeTeste();
		Instant agora = h("08:30");
		var opcoes = t.motor().calcular(agora, TERCA_0000, QUARTA_0000, null, null, 50);
		assertThat(inicios(opcoes)).doesNotContain(h("09:00"), h("10:00")).contains(h("10:30"));
	}

	@Test
	void horizonte_limita_o_ultimo_dia() {
		var t = new RetratoDeTeste();
		t.horizonteDias = 1;
		var opcoes = t.motor().calcular(AGORA, h("2026-12-07T12:00"), h("2026-12-12T00:00"), null, null, 50);
		// hoje é segunda 07/12; com 1 dia de horizonte, até o fim de terça 08/12
		assertThat(opcoes).isNotEmpty().allSatisfy(o -> assertThat(o.fim()).isBeforeOrEqualTo(h("2026-12-09T00:00")));
	}

	@Test
	void o_servico_precisa_caber_inteiro_numa_faixa() {
		var t = new RetratoDeTeste();
		t.expediente = "{\"ter\":[[\"09:00\",\"12:00\"],[\"13:00\",\"18:00\"]]}";
		t.duracaoMin = 120;
		assertThat(inicios(terca(t))).doesNotContain(h("11:00"), h("12:00"), h("12:30")).contains(h("10:00"), h("13:00"));
	}

	@Test
	void faixas_encostadas_contam_como_uma() {
		var t = new RetratoDeTeste();
		t.expediente = "{\"ter\":[[\"08:00\",\"12:00\"],[\"12:00\",\"18:00\"]]}";
		t.duracaoMin = 120;
		assertThat(inicios(terca(t))).contains(h("11:00"));
	}

	@Test
	void intervalo_depois_do_proprio_servico_precisa_estar_livre() {
		var t = new RetratoDeTeste().ocupado(1, "11:30", "12:30", 0);
		t.intervaloDepoisMin = 30;
		assertThat(inicios(terca(t))).contains(h("10:00")).doesNotContain(h("10:30"), h("11:00"));
	}

	@Test
	void intervalo_do_compromisso_anterior_tambem_conta() {
		var t = new RetratoDeTeste().ocupado(1, "09:00", "10:00", 30);
		assertThat(inicios(terca(t))).doesNotContain(h("10:00")).contains(h("10:30"));
	}

	@Test
	void dois_tipos_de_recurso_exigem_um_de_cada_livre() {
		var t = new RetratoDeTeste().sala(10, "Sala 1").ocupado(10, "10:00", "11:00", 0).ocupado(1, "14:00", "15:00", 0);
		var inicios = inicios(terca(t));
		assertThat(inicios).as("sala ocupada").doesNotContain(h("10:00"), h("09:30"), h("10:30"));
		assertThat(inicios).as("profissional ocupada").doesNotContain(h("14:00"), h("14:30"));
		assertThat(inicios).contains(h("09:00"), h("11:00"), h("15:00"));
		assertThat(terca(t).get(0).recursos()).extracting(r -> r.tipo()).containsExactly(Tipo.PROFISSIONAL, Tipo.SALA);
	}

	@Test
	void a_equipe_marca_fora_do_expediente_e_em_bloqueio_quando_as_regras_de_oferta_nao_valem() {
		var t = new RetratoDeTeste().bloqueio(null, "10:00", "12:00");
		var motor = t.motor();
		assertThat(motor.escolher(h("10:00"), java.util.Map.of(), null, true, false)).as("regras de oferta: bloqueado").isEmpty();
		assertThat(motor.escolher(h("10:00"), java.util.Map.of(), null, false, false)).as("equipe: livre").isPresent();
		assertThat(motor.escolher(h("07:00"), java.util.Map.of(), null, false, false)).as("equipe, fora do expediente").isPresent();
		assertThat(motor.escolher(h("07:00"), java.util.Map.of(), null, true, false)).isEmpty();
	}

	@Test
	void o_texto_vem_no_fuso_da_agenda_e_o_fuso_muda_o_dia() {
		var t = new RetratoDeTeste();
		t.fuso = ZoneId.of("America/Manaus");
		var opcoes = t.motor().calcular(AGORA, h("2026-12-08T00:00"), h("2026-12-09T00:00"), null, null, 1);
		assertThat(opcoes).isNotEmpty();
		assertThat(opcoes.get(0).texto()).startsWith("terça, 08/12");
	}
}
