package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * CA11b.10: conexao recusada (porta fechada do loopback) no GET dos lembretes e das revisoes: WARNING com o texto da 11a sem o
 * token, volta devolve 0, nenhum envio. Nenhuma rede real: a porta e do loopback.
 */
@Timeout(180)
class RotinaCentralRecusadaTest extends BaseDaRotina {

	@DynamicPropertySource
	static void portaFechada(DynamicPropertyRegistry registro) {
		sobrescreverUrlDaCentral(CentralFalsa.urlFechada());
	}

	// port: test_ca19_7_central_fora_do_ar_nao_derruba[_recusada], test_ca34_5_central_fora_do_ar_nao_derruba_e_o_lembrete_da_volta_sai[_recusada]
	@Test
	void ca11b_10_conexao_recusada_da_o_warning_e_devolve_0_sem_envio() {
		assertThat(volta()).isZero();
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(reservas() + reservasRev()).isZero();
		assertThat(avisos("Lembretes da Central: Não consegui conectar à Central agora; nada foi enviado. Tente daqui a pouco.")).isEqualTo(1);
		assertThat(avisos("Revisões da Central: Não consegui conectar à Central agora; nada foi enviado. Tente daqui a pouco.")).isEqualTo(1);
		var tudo = log.tudo().toLowerCase();
		assertThat(tudo).doesNotContain("refused").doesNotContain("bearer");
	}
}
