package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/** CART.6 (spec RT): no número em teste (o A, id 2) a retomada só alcança o telefone liberado. */
@TestPropertySource(properties = {"assistente.retomada.ativo=true", "assistente.resposta-restrita.telefones=2:5542999990001"})
@Timeout(300)
class RetomadaRestritaTest extends BaseDaRetomada {

	@Test
	void cart6_so_o_telefone_liberado_e_retomado() {
		assertThat(numA).isEqualTo(2);
		retomavel(CLI2);
		relogio.definir(LocalDateTime.of(2026, 10, 14, 12, 0));
		assertThat(laco.voltar()).as("fora da lista").isZero();
		retomavel(CLI);
		assertThat(laco.voltar()).as("o liberado").isEqualTo(1);
		assertThat(enviadasAo(CLI2)).isEmpty();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}
}
