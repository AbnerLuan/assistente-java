package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CAG3.1 (spec AG3): o que a equipe faz no painel, pelas rotas, o motor (o que a IA usará) enxerga na consulta seguinte. Sexta, 16/10/2026, com a Carla das 09:00 às 18:00. */
class PainelRefleteNoMotorTest extends BaseDoCalendario {

	private static final String DIA = "2026-10-16";

	@Test
	void cag3_1_marcar_mover_cancelar_e_bloquear_pelo_painel_aparecem_no_motor() {
		assertThat(livres(DIA)).contains("15:00", "16:00");

		var criado = marcar(DIA + "T15:00", "Ana Teste");
		long id = criado.get("id").asLong();
		assertThat(livres(DIA)).as("marcado às 15:00: o motor deixa de oferecer 15:00").doesNotContain("15:00");

		var movido = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"" + DIA + "T16:00\",\"encaixe\":false}");
		assertThat(status(movido)).as(texto(movido)).isEqualTo(200);
		assertThat(livres(DIA)).as("mover para 16:00 devolve 15:00 e tira 16:00").contains("15:00").doesNotContain("16:00");

		var cancelado = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":false}");
		assertThat(status(cancelado)).as(texto(cancelado)).isEqualTo(200);
		assertThat(livres(DIA)).as("cancelar devolve 16:00").contains("16:00");

		var bloqueio = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":false,\"de\":\"" + DIA + "\",\"inicio\":\"10:00\",\"fim\":\"12:00\",\"motivo\":\"Reunião\"}");
		assertThat(status(bloqueio)).as(texto(bloqueio)).isEqualTo(201);
		assertThat(livres(DIA)).as("bloquear 10:00-12:00 tira as opções do intervalo").doesNotContain("10:00", "10:30", "11:00").contains("09:00", "12:00");

		var removido = pedirFora("DELETE", B + "/bloqueios/" + corpo(bloqueio).get("id").asLong(), recepcao, null);
		assertThat(status(removido)).isEqualTo(204);
		assertThat(livres(DIA)).as("remover o bloqueio devolve as opções").contains("10:00", "10:30", "11:00");
	}
}
