package br.com.confirmia.assistente.contrato;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** CA20.4: o comparador do contrato pega rota a mais, rota a menos e método trocado; nome de variável não conta. */
class ComparadorDeRotasTest {

	private static final Set<String> CONTRATO = Set.of("GET /api/numeros", "PATCH /api/numeros/{id}");

	@Test
	void ca20_4_iguais_nao_tem_diferenca() {
		assertThat(ComparadorDeRotas.diferencas(Set.of("GET /api/numeros", "PATCH /api/numeros/{id}"), CONTRATO)).isEmpty();
	}

	@Test
	void ca20_4_rota_a_mais_no_java_reprova_citando_a_rota() {
		assertThat(ComparadorDeRotas.diferencas(Set.of("GET /api/numeros", "PATCH /api/numeros/{id}", "POST /api/novo"), CONTRATO))
				.containsExactly("só no Java: POST /api/novo");
	}

	@Test
	void ca20_4_rota_a_menos_no_java_reprova_citando_a_rota() {
		assertThat(ComparadorDeRotas.diferencas(Set.of("GET /api/numeros"), CONTRATO))
				.containsExactly("só no contrato: PATCH /api/numeros/{}");
	}

	@Test
	void ca20_4_metodo_trocado_reprova_nos_dois_lados() {
		assertThat(ComparadorDeRotas.diferencas(Set.of("GET /api/numeros", "PUT /api/numeros/{id}"), CONTRATO))
				.containsExactly("só no Java: PUT /api/numeros/{}", "só no contrato: PATCH /api/numeros/{}");
	}

	@Test
	void ca20_4_nome_da_variavel_de_caminho_nao_e_diferenca() {
		assertThat(ComparadorDeRotas.diferencas(Set.of("GET /api/numeros", "PATCH /api/numeros/{numeroId}"), CONTRATO)).isEmpty();
	}
}
