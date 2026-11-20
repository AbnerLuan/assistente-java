package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA11b.12 com CENTRAL_NUMERO invalido ("abc123"): as rotinas nao enviam nem consultam, com o WARNING uma vez por hora. */
@Timeout(180)
class RotinaNumeroInvalidoTest extends BaseDaRotina {

	@DynamicPropertySource
	static void numeroInvalido(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.numero", "abc123");
	}

	// port: test_destino_indisponivel_nao_envia_nem_chama_a_central[numero_invalido], test_ca34_5_numero_do_dono_invalido_ou_conversa_nao_autorizada_nao_consulta
	@Test
	void ca11b_12_numero_do_dono_invalido_nao_envia_nem_consulta() {
		falsa.lembretes.add(item());
		falsa.pendentes.add(rev());
		assertThat(volta()).isZero();
		assertThat(volta()).isZero();
		assertThat(voltaRev()).isZero();
		assertThat(central.pedidos()).isEmpty();
		assertThat(tentativas()).isZero();
		assertThat(avisos("Lembretes da Central não enviados: CENTRAL_NUMERO inválido")).isEqualTo(1);
	}
}
