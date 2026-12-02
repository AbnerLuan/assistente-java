package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * CAG5.7: o lembrete sai em {@code inicio − lembrete_min_antes} dentro da janela; desligado, nunca; atrasado mais de 30 min, {@code pulada}; o que cairia antes das 08:00 sai às 08:00 se
 * ainda faltar mais de 30 min.
 */
class LembreteTest extends BaseDaConfirmacao {

	@Test
	void cag5_7_sai_na_hora_do_lembrete_e_so_uma_vez() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(14, 0), "confirmado");
		sextaAs(11, 59);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		sextaAs(12, 0);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("Lembrete: seu horário de Corte é hoje às 14:00. Até já!");
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
		assertThat(eventosDoSistema(c, "lembrete_enviado")).isEqualTo(1);
		assertThat(passarEVoltar(600)).isZero();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	@Test
	void cag5_7_desligado_nunca_sai() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(14, 0), "marcado");
		semearAg("UPDATE agenda SET confirmacao_ativa = false WHERE id = 1");
		sextaAs(12, 0);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		sextaAs(13, 59);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(linhasDeEnvio(c, "lembrete")).isEmpty();
	}

	@Test
	void cag5_7_atrasado_mais_de_30_min_fica_pulado() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(15, 0), "marcado");
		sextaAs(13, 40);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c, "lembrete")).isEqualTo("atrasado");
		assertThat(envios()).isEmpty();
	}

	@Test
	void cag5_7_o_que_cairia_antes_das_08_sai_as_08_se_faltar_mais_de_30_min() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		long cedo = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(9, 0), "marcado");
		long muitoCedo = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(8, 20), "marcado");
		sextaAs(7, 59);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		sextaAs(8, 0);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(estadoDoEnvio(cedo, "lembrete")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(muitoCedo, "lembrete")).as("faltam só 20 min às 08:00").isEqualTo("pulada");
		assertThat(motivoDoEnvio(muitoCedo, "lembrete")).isEqualTo("janela");
		assertThat(enviadasAo(CLI2)).isEmpty();
	}
}
