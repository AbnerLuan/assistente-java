package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** CAR.20 (spec R, R4): com {@code assistente.relatorios.mensal.ativo=false} nenhuma volta emite {@code mensal}; os marcos seguem. */
@TestPropertySource(properties = "assistente.relatorios.mensal.ativo=false")
class RelatorioMensalDesligadoTest extends BaseDosRelatorios {

	@Autowired
	private MarcosDoRelatorio marcos;

	@Test
	void car20_com_a_chave_do_mensal_desligada_nenhuma_volta_emite_mensal() {
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		ForaDoContexto.chamar(marcos::volta);
		assertThat(quantos(2, "mensal")).isZero();
		assertThat(quantos(2, "teste_d3")).as("os marcos seguem").isEqualTo(1);
	}
}
