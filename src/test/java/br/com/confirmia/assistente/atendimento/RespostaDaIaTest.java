package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.RespostaDaIa.Fatos;

/** CAU5.4.1 (spec U5 lote 2): a função pura devolve o primeiro motivo que vale, na ordem da spec. */
class RespostaDaIaTest {

	/** Tudo certo: número ativo, conectado, IA primeiro, com serviços, provedor, sem limite. */
	private static Fatos ok() {
		return new Fatos(true, "atendimento", "conectado", "ia_primeiro", true, true, true, false, false, 120);
	}

	private static Fatos com(java.util.function.UnaryOperator<Fatos> mudanca) {
		return mudanca.apply(ok());
	}

	private static String motivo(Fatos f) {
		return RespostaDaIa.decidir(f).motivo();
	}

	@Test
	void cau5_4_1_cada_motivo() {
		assertThat(motivo(com(f -> new Fatos(false, f.papel(), f.conexao(), f.modo(), true, true, true, false, false, 0)))).isEqualTo("inativo");
		assertThat(motivo(com(f -> new Fatos(true, "comandos", f.conexao(), f.modo(), true, true, true, false, false, 0)))).isEqualTo("comandos");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), "desconectado", f.modo(), true, true, true, false, false, 0)))).isEqualTo("desconectado");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), "conectando", f.modo(), true, true, true, false, false, 0)))).isEqualTo("desconectado");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), f.conexao(), "desligado", true, true, true, false, false, 0)))).isEqualTo("desligado");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), f.conexao(), "sombra", true, true, true, false, false, 0)))).isEqualTo("sombra");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), f.conexao(), f.modo(), false, true, true, false, false, 0)))).isEqualTo("sem_servicos");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), f.conexao(), f.modo(), true, false, true, false, false, 0)))).isEqualTo("sem_provedor");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), f.conexao(), "so_fora_do_horario", true, true, true, false, false, 0))))
				.isEqualTo("dentro_do_horario");
		assertThat(motivo(com(f -> new Fatos(true, f.papel(), f.conexao(), f.modo(), true, true, true, false, true, 0)))).isEqualTo("limite");
	}

	@Test
	void cau5_4_1_os_motivos_que_respondem() {
		assertThat(RespostaDaIa.decidir(ok())).extracting(RespostaDaIa.Resposta::responde, RespostaDaIa.Resposta::motivo).containsExactly(true,
				"ia_primeiro");
		var humano = RespostaDaIa.decidir(new Fatos(true, "atendimento", "conectado", "humano_primeiro", true, true, true, false, false, 120));
		assertThat(humano.responde()).isTrue();
		assertThat(humano.frase()).isEqualTo("Sim, se o colaborador não responder em 2 min");
		assertThat(motivo(new Fatos(true, "atendimento", "conectado", "so_fora_do_horario", true, true, false, false, false, 0)))
				.isEqualTo("fora_do_horario");
		assertThat(motivo(new Fatos(true, "atendimento", "conectado", "so_fora_do_horario", true, true, false, true, false, 0)))
				.isEqualTo("fora_do_horario_sem_horario");
	}

	@Test
	void cau5_4_1_a_ordem_vale_quando_dois_motivos_juntos() {
		// desconectado vence o modo pausado, que vence a falta de serviços, que vence o limite
		assertThat(motivo(new Fatos(true, "atendimento", "desconectado", "desligado", false, true, true, false, true, 0))).isEqualTo("desconectado");
		assertThat(motivo(new Fatos(true, "atendimento", "conectado", "desligado", false, true, true, false, true, 0))).isEqualTo("desligado");
		assertThat(motivo(new Fatos(true, "atendimento", "conectado", "ia_primeiro", false, false, true, false, true, 0))).isEqualTo("sem_servicos");
		assertThat(motivo(new Fatos(true, "atendimento", "conectado", "ia_primeiro", true, false, true, false, true, 0))).isEqualTo("sem_provedor");
		// dentro do horário (só fora do horário) vence o limite: a IA não responderia de qualquer jeito
		assertThat(motivo(new Fatos(true, "atendimento", "conectado", "so_fora_do_horario", true, true, true, false, true, 0)))
				.isEqualTo("dentro_do_horario");
		assertThat(motivo(new Fatos(false, "comandos", "desconectado", "desligado", false, false, true, false, true, 0))).isEqualTo("inativo");
	}

	@Test
	void cau5_4_6_a_frase_e_a_mesma_para_o_mesmo_motivo() {
		assertThat(RespostaDaIa.decidir(com(f -> new Fatos(true, f.papel(), f.conexao(), "desligado", true, true, true, false, false, 0))).frase())
				.isEqualTo("Não: modo Desligado");
		assertThat(RespostaDaIa.frase("sem_servicos", 0)).startsWith("Não");
		assertThat(RespostaDaIa.frase("sombra", 0)).contains("acompanhado");
	}
}
