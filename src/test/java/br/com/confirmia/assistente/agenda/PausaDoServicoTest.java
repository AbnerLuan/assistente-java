package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * CAG1.2: o serviço de 90 min com pausa de 30 min a partir dos 30 min, que exige profissional e sala, marcado às 10:00: a profissional fica livre na pausa (10:30 a 11:00) e a sala não.
 * Quatro combinações de profissional e sala na janela da pausa, pela operação e pelo motor.
 */
class PausaDoServicoTest {

	@Test
	void cag1_2_a_profissional_fica_livre_na_pausa_e_a_sala_nao() {
		var t = AgendaDeTeste.nova();
		long sala1 = t.recurso(Tipo.SALA, "Sala 1", 0);
		long sala2 = t.recurso(Tipo.SALA, "Sala 2", 1);
		long longo = t.servico("Longo", 90, 30, 30, 0, true, t.carlaId, sala1);
		long curto = t.servico("Curto", 30, null, null, 0, true, t.carlaId, sala1, sala2);
		long soCarla = t.servico("So Carla", 30, null, null, 0, true, t.carlaId);
		long soSala1 = t.servico("So Sala 1", 30, null, null, 0, true, sala1);

		var longoMarcado = t.operacoes.marcar(t.pedido(longo, terca("10:00"), Origem.PAINEL));
		assertThat(longoMarcado.recursos()).extracting(RecursoEscolhido::tipo).containsExactlyInAnyOrder(Tipo.PROFISSIONAL, Tipo.SALA);
		// a profissional ganhou duas ocupações (antes e depois da pausa) e a sala uma
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE recurso_id = " + t.carlaId)).isEqualTo(2);
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE recurso_id = " + sala1)).isEqualTo(1);

		// o motor: 10:30 serve para a profissional e não para a sala
		assertThat(t.livres(soCarla, terca("09:00"), terca("18:00"), 50)).extracting(Opcao::inicio).contains(terca("10:30")).doesNotContain(terca("10:00"),
				terca("11:00"));
		assertThat(t.livres(soSala1, terca("09:00"), terca("18:00"), 50)).extracting(Opcao::inicio)
				.doesNotContain(terca("10:00"), terca("10:30"), terca("11:00")).contains(terca("11:30"));

		// profissional livre na pausa + sala livre: grava
		var outraSala = t.operacoes.marcar(
				t.com(t.pedido(curto, terca("10:30"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, t.carlaId, Tipo.SALA, sala2), false, false, null, null));
		assertThat(outraSala.recursos()).extracting(RecursoEscolhido::id).containsExactlyInAnyOrder(t.carlaId, sala2);

		// profissional livre na pausa + mesma sala: recusa
		assertThat(AgendaDeTeste.erro(
				() -> t.operacoes.marcar(t.com(t.pedido(curto, terca("10:30"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, t.carlaId, Tipo.SALA, sala1), false,
						false, null, null)))
				.codigo()).isEqualTo("horario_ocupado");

		// profissional ocupada (antes da pausa) + sala livre: recusa
		assertThat(AgendaDeTeste.erro(
				() -> t.operacoes.marcar(t.com(t.pedido(curto, terca("10:00"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, t.carlaId, Tipo.SALA, sala2), false,
						false, null, null)))
				.codigo()).isEqualTo("horario_ocupado");

		// profissional ocupada (depois da pausa) + sala livre: recusa
		assertThat(AgendaDeTeste.erro(
				() -> t.operacoes.marcar(t.com(t.pedido(curto, terca("11:00"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, t.carlaId, Tipo.SALA, sala2), false,
						false, null, null)))
				.codigo()).isEqualTo("horario_ocupado");
		assertThat(t.contar("agenda_compromisso")).isEqualTo(2);
		assertThat(List.of(longoMarcado)).hasSize(1);
	}
}
