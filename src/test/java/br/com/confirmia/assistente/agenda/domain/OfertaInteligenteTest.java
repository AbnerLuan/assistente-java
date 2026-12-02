package br.com.confirmia.assistente.agenda.domain;

import static br.com.confirmia.assistente.agenda.domain.RetratoDeTeste.AGORA;
import static br.com.confirmia.assistente.agenda.domain.RetratoDeTeste.h;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.Periodo;

/** CAG1.4 (unidade): a ordem da oferta inteligente. */
class OfertaInteligenteTest {

	private static List<Instant> inicios(List<Opcao> opcoes) {
		return opcoes.stream().map(Opcao::inicio).toList();
	}

	private static List<Opcao> terca(RetratoDeTeste t, int quantidade) {
		return t.motor().calcular(AGORA, h("08:00"), h("2026-12-09T00:00"), null, null, quantidade);
	}

	@Test
	void a_primeira_opcao_encosta_no_fim_do_compromisso_e_nao_deixa_o_dia_furado() {
		var t = new RetratoDeTeste().ocupado(1, "09:00", "10:00", 0);
		assertThat(terca(t, 3).get(0).inicio()).isEqualTo(h("10:00"));
	}

	@Test
	void buraco_menor_que_o_menor_servico_tira_a_opcao_do_primeiro_grupo() {
		// ocupado 09:00-10:00; menor serviço 60: 10:30 deixaria 30 min de buraco (nenhum serviço cabe) e vai para depois das que encostam
		var t = new RetratoDeTeste().ocupado(1, "09:00", "10:00", 0);
		t.menorServicoMin = 60;
		var opcoes = inicios(terca(t, 50));
		assertThat(opcoes.indexOf(h("10:00"))).isLessThan(opcoes.indexOf(h("10:30")));
		assertThat(opcoes.indexOf(h("17:00"))).as("encosta no fim do expediente").isLessThan(opcoes.indexOf(h("10:30")));
	}

	@Test
	void no_maximo_duas_opcoes_no_mesmo_dia_salvo_consulta_de_um_dia_so() {
		var t = new RetratoDeTeste();
		var tresDias = t.motor().calcular(AGORA, h("08:00"), h("2026-12-11T00:00"), null, null, 6);
		assertThat(tresDias).hasSize(6);
		assertThat(tresDias.stream()
				.collect(
						java.util.stream.Collectors.groupingBy(o -> o.inicio().atZone(RetratoDeTeste.SP).toLocalDate(), java.util.stream.Collectors.counting()))
				.values()).allSatisfy(n -> assertThat(n).isLessThanOrEqualTo(2L));
		assertThat(terca(t, 5)).as("consulta de um dia só: sem o limite de 2").hasSize(5);
	}

	@Test
	void o_periodo_pedido_filtra_pela_hora_local() {
		var t = new RetratoDeTeste();
		var tarde = t.motor().calcular(AGORA, h("08:00"), h("2026-12-09T00:00"), null, Periodo.TARDE, 50);
		assertThat(tarde).isNotEmpty().allSatisfy(o -> assertThat(o.inicio().atZone(RetratoDeTeste.SP).getHour()).isBetween(12, 17));
		var manha = t.motor().calcular(AGORA, h("08:00"), h("2026-12-09T00:00"), null, Periodo.MANHA, 50);
		assertThat(manha).isNotEmpty().allSatisfy(o -> assertThat(o.inicio().atZone(RetratoDeTeste.SP).getHour()).isBetween(9, 11));
		assertThat(t.motor().calcular(AGORA, h("08:00"), h("2026-12-09T00:00"), null, Periodo.NOITE, 50)).isEmpty();
	}

	@Test
	void o_recurso_preferido_vem_antes() {
		var t = new RetratoDeTeste().profissional(2, "Bia", 1, null).ocupado(1, "09:00", "10:00", 0);
		var comPreferencia = t.motor().calcular(AGORA, h("08:00"), h("2026-12-09T00:00"), 2L, null, 3);
		assertThat(comPreferencia).first().satisfies(o -> assertThat(o.recursos().get(0).id()).isEqualTo(2L));
	}

	@Test
	void inicio_colado_fora_da_grade_e_oferecido() {
		// passo 60 ancorado em 09:30; o compromisso termina às 10:00: o 10:00 vem do início colado
		var t = new RetratoDeTeste().ocupado(1, "09:30", "10:00", 0);
		t.expediente = "{\"ter\":[[\"09:30\",\"18:00\"]]}";
		t.passoMin = 60;
		var inicios = inicios(terca(t, 50));
		assertThat(inicios).contains(h("10:00")).as("e a grade ancorada").contains(h("10:30"));
		assertThat(inicios).doesNotContain(h("09:30"));
	}

	@Test
	void inicio_colado_antes_do_proximo_compromisso() {
		// grade de 60 a partir das 09:00; compromisso às 14:30: o 13:30 (início menos a duração) só existe como colado
		var t = new RetratoDeTeste().ocupado(1, "14:30", "15:30", 0);
		t.passoMin = 60;
		assertThat(inicios(terca(t, 50))).contains(h("13:30"));
	}
}
