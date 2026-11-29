package br.com.confirmia.assistente.base.equipe.provisionamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Spec U, CAU2.4: CPF e CNPJ (numérico e alfanumérico) com dígito verificador; sequência repetida e tamanho errado recusados. Documentos sintéticos de cálculo. */
class DocumentosFiscaisTest {

	@Test
	void cau2_4_cpf_valido_passa() {
		for (String cpf : List.of("52998224725", "11144477735", "39053344705")) {
			assertThat(DocumentosFiscais.erro(cpf)).as(cpf).isNull();
		}
	}

	@Test
	void cau2_4_cpf_com_digito_errado_sequencia_repetida_ou_letra_e_invalido() {
		for (String cpf : List.of("52998224726", "52998224715", "11111111111", "99999999999", "00000000000", "1234567890", "5299822472A", "")) {
			assertThat(DocumentosFiscais.erro(cpf)).as(cpf).isEqualTo("Value error, CPF inválido");
		}
	}

	@Test
	void cau2_4_cnpj_numerico_valido_passa() {
		for (String cnpj : List.of("11222333000181", "11444777000161", "45997418000153")) {
			assertThat(DocumentosFiscais.erro(cnpj)).as(cnpj).isNull();
		}
	}

	@Test
	void cau2_4_cnpj_alfanumerico_da_receita_passa() {
		// o exemplo da IN RFB 2.229/2024 (12.ABC.345/01DE-35)
		assertThat(DocumentosFiscais.erro("12ABC34501DE35")).isNull();
		assertThat(DocumentosFiscais.cnpjValido("12ABC34501DE35")).isTrue();
	}

	@Test
	void cau2_4_cnpj_com_digito_errado_repetido_ou_formato_errado_e_invalido() {
		for (String cnpj : List.of("11222333000182", "11222333000191", "12ABC34501DE36", "12ABC34501DE45", "11111111111111", "00000000000000", "ABCDEFGHIJKLMN",
				"12ABC34501DEA5", "1122233300018", "112223330001812", "12abc34501de35")) {
			assertThat(DocumentosFiscais.erro(cnpj)).as(cnpj).isEqualTo("Value error, CNPJ inválido");
		}
	}

	@Test
	void cau2_4_a_letra_vale_o_codigo_ascii_menos_48() {
		// trocar uma letra por outra muda a soma: o mesmo DV não serve
		assertThat(DocumentosFiscais.cnpjValido("12ABD34501DE35")).isFalse();
	}
}
