package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * CA10.14 (D8, agentes.py:679-689): corte_da_janela deixa ~JANELA_MIN (30) mensagens e começa por user; até JANELA_MAX (60) não
 * corta. Unitário puro, sobre a lista de papéis.
 */
class CorteDaJanelaTest {

	private static List<String> alternado(int pares) {
		var l = new ArrayList<String>();
		for (int i = 0; i < pares; i++) {
			l.add("user");
			l.add("assistant");
		}
		return l;
	}

	// port: test_corte_ate_60_nao_corta
	@Test
	void ca10_14_ate_60_mensagens_nao_corta() {
		assertThat(ResumoDoHistorico.corteDaJanela(alternado(30))).isNull();
		assertThat(ResumoDoHistorico.corteDaJanela(List.of())).isNull();
		assertThat(ResumoDoHistorico.corteDaJanela(List.of("user"))).isNull();
	}

	// port: test_corte_acima_de_60_deixa_cerca_de_30_comecando_por_user
	@Test
	void ca10_14_acima_de_60_deixa_cerca_de_30_comecando_por_user() {
		var papeis = alternado(31);
		Integer i = ResumoDoHistorico.corteDaJanela(papeis);
		assertThat(i).isNotNull();
		assertThat(papeis.get(i)).isEqualTo("user");
		assertThat(papeis.size() - i).isBetween(30, 32);
	}

	// port: test_corte_sem_user_depois_do_inicio
	@Test
	void ca10_14_sem_user_depois_do_inicio_nao_corta() {
		var papeis = new ArrayList<String>();
		papeis.add("user");
		papeis.addAll(Collections.nCopies(70, "assistant"));
		assertThat(ResumoDoHistorico.corteDaJanela(papeis)).isNull();
	}

	// port: test_corte_so_users
	@Test
	void ca10_14_so_users_corta_em_61_menos_30() {
		assertThat(ResumoDoHistorico.corteDaJanela(Collections.nCopies(61, "user"))).isEqualTo(31);
	}

	@Test
	void ca10_14_recua_ate_um_user_e_senao_avanca() {
		// 61 itens: o ponto inicial é o 31; ali e atrás só há assistant até o índice 29; o user mais próximo atrás vale
		var papeis = new ArrayList<String>(Collections.nCopies(61, "assistant"));
		papeis.set(0, "user");
		papeis.set(29, "user");
		assertThat(ResumoDoHistorico.corteDaJanela(papeis)).isEqualTo(29);
		// sem user atrás do ponto, mas com um depois dele: avança
		var avanca = new ArrayList<String>(Collections.nCopies(61, "assistant"));
		avanca.set(0, "assistant");
		avanca.set(40, "user");
		assertThat(ResumoDoHistorico.corteDaJanela(avanca)).isEqualTo(40);
	}

	@Test
	void ca10_14_exatamente_61_alternado_corta_no_primeiro_user_a_partir_do_recuo() {
		var papeis = alternado(30);
		papeis.add("user");
		Integer i = ResumoDoHistorico.corteDaJanela(papeis);
		assertThat(i).isNotNull();
		assertThat(papeis.get(i)).isEqualTo("user");
		assertThat(i).isEqualTo(30); // inicio = 61 - 30 = 31 (assistant) -> recua para 30 (user)
	}
}
