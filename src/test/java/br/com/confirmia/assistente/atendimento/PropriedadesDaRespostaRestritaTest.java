package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CART.4 (spec RT): o formato da lista de telefones do número em teste. */
class PropriedadesDaRespostaRestritaTest {

	@Test
	void vazia_nao_restringe_ninguem() {
		assertThat(new PropriedadesDaRespostaRestrita(" ").porNumero()).isEmpty();
	}

	@Test
	void junta_os_telefones_do_mesmo_numero() {
		assertThat(new PropriedadesDaRespostaRestrita("3:5542999990001, 3:5542999990002,4:5542999990001").porNumero())
				.isEqualTo(Map.of(3L, Set.of("5542999990001", "5542999990002"), 4L, Set.of("5542999990001")));
	}

	@ParameterizedTest
	@ValueSource(strings = {"5542999990001", "3:42999990001", "3:", "x:5542999990001", "3:5542999990001,", "3:+5542999990001"})
	void cart4_fora_do_formato_reprova_sem_mostrar_o_telefone(String valor) {
		assertThatThrownBy(() -> new PropriedadesDaRespostaRestrita(valor).porNumero()).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("fora do formato").hasMessageNotContaining("99999");
	}
}
