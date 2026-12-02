package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.domain.Distribuicao.Candidato;

/** CAG1.16 (unidade): equilibrio = menos minutos marcados no dia; prioridade = menor ordem. */
class DistribuicaoTest {

	private static final List<Candidato> LIVRES = List.of(new Candidato(1, 0), new Candidato(2, 1), new Candidato(3, 2));

	@Test
	void equilibrio_escolhe_quem_tem_menos_minutos_no_dia() {
		assertThat(Distribuicao.escolher("equilibrio", LIVRES, Map.of(1L, 120L, 2L, 30L, 3L, 90L), null).id()).isEqualTo(2);
	}

	@Test
	void equilibrio_empata_pela_ordem() {
		assertThat(Distribuicao.escolher("equilibrio", LIVRES, Map.of(), null).id()).isEqualTo(1);
		assertThat(Distribuicao.escolher("equilibrio", List.of(new Candidato(7, 3), new Candidato(5, 3)), Map.of(), null).id()).as("mesma ordem: o menor id")
				.isEqualTo(5);
	}

	@Test
	void prioridade_escolhe_a_menor_ordem_mesmo_com_o_dia_cheio() {
		assertThat(Distribuicao.escolher("prioridade", LIVRES, Map.of(1L, 400L), null).id()).isEqualTo(1);
		assertThat(Distribuicao.escolher("prioridade", List.of(new Candidato(2, 1), new Candidato(3, 2)), Map.of(), null).id()).isEqualTo(2);
	}

	@Test
	void o_preferido_vence_quando_esta_entre_os_livres() {
		assertThat(Distribuicao.escolher("equilibrio", LIVRES, Map.of(3L, 500L), 3L).id()).isEqualTo(3);
		assertThat(Distribuicao.escolher("equilibrio", List.of(new Candidato(1, 0)), Map.of(), 9L).id()).isEqualTo(1);
	}
}
