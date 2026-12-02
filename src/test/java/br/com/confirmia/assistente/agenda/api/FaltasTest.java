package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/**
 * CAG5.10 (spec AG5, DG5.12): o contador de faltas do cartão conta só os últimos 12 meses daquela conversa; o relatório Agenda › Faltas bate com os compromissos do cenário (total, faltas,
 * taxa, por serviço, "sem registro" à parte); a rota pede a função {@code agenda} (ver) e recusa período inválido.
 */
class FaltasTest extends BaseDoCalendario {

	private void inserir(String servico, String conversa, String nome, String inicioLocal, String situacao) {
		var ini = LocalDateTime.parse(inicioLocal).atZone(SP).toInstant();
		comoSuperusuarioExecutar(
				"INSERT INTO agenda_compromisso (tenant_id, agenda_id, servico_id, titulo, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (2, "
						+ agendaId + ", " + servico + ", " + ("NULL".equals(servico) ? "'Livre'" : "''") + ", " + conversa + ", '" + nome + "', '" + ini
						+ "', '" + ini.plusSeconds(3600) + "', '"
						+ situacao + "', 'painel', now(), now())");
	}

	@Test
	void cag5_10_o_relatorio_bate_com_o_cenario_e_o_sem_registro_fica_fora_da_taxa() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		String s = Long.toString(limpeza);
		for (int dia : new int[]{5, 6, 7}) {
			inserir(s, "NULL", "At" + dia, "2026-10-0" + dia + "T10:00", "atendido");
		}
		inserir(s, "NULL", "Fa1", "2026-10-08T10:00", "faltou");
		inserir(s, "NULL", "Fa2", "2026-10-09T10:00", "faltou");
		inserir(s, "NULL", "Sem", "2026-10-10T10:00", "marcado");
		inserir(s, "NULL", "Canc", "2026-10-11T10:00", "cancelado");
		inserir(s, "NULL", "Futuro", "2026-10-15T16:00", "marcado");
		inserir(s, "NULL", "Antigo", "2026-09-20T10:00", "faltou");
		inserir("NULL", "NULL", "Livre", "2026-10-13T10:00", "faltou");

		var r = get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var j = corpo(r);
		assertThat(j.get("de").asString()).isEqualTo("2026-10-01");
		assertThat(j.get("total").asInt()).isEqualTo(7);
		assertThat(j.get("atendidos").asInt()).isEqualTo(3);
		assertThat(j.get("faltas").asInt()).isEqualTo(3);
		assertThat(j.get("sem_registro").asInt()).isEqualTo(1);
		assertThat(j.get("taxa").asDouble()).isEqualTo(50.0);
		var limpezaOut = j.get("por_servico").get(0);
		assertThat(limpezaOut.get("nome").asString()).isEqualTo("Limpeza de pele");
		assertThat(limpezaOut.get("total").asInt()).isEqualTo(6);
		assertThat(limpezaOut.get("faltas").asInt()).isEqualTo(2);
		assertThat(limpezaOut.get("sem_registro").asInt()).isEqualTo(1);
		assertThat(limpezaOut.get("taxa").asDouble()).isEqualTo(40.0);
		var livre = j.get("por_servico").get(1);
		assertThat(livre.get("nome").asString()).isEqualTo("Sem serviço");
		assertThat(livre.get("servico_id").isNull()).isTrue();
		assertThat(livre.get("taxa").asDouble()).isEqualTo(100.0);
		// o dia 15 só conta o que já passou (o de 16:00 ainda não)
		assertThat(corpo(get(soVer, "/faltas?de=2026-10-15&ate=2026-10-15")).get("total").asInt()).isZero();
	}

	@Test
	void cag5_10_o_contador_do_cartao_conta_so_os_ultimos_12_meses_daquela_conversa() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		long ana = conversa(JID_ANA, "Ana");
		long beto = conversa(JID_ANA2, "Beto");
		String s = Long.toString(limpeza);
		inserir(s, Long.toString(ana), "Ana", "2026-10-08T10:00", "faltou");
		inserir(s, Long.toString(ana), "Ana", "2026-03-09T10:00", "faltou");
		inserir(s, Long.toString(ana), "Ana", "2025-08-01T10:00", "faltou");
		inserir(s, Long.toString(beto), "Beto", "2026-10-09T10:00", "faltou");
		var marcado = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-20T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\",\"conversa_id\":" + ana
						+ "},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(marcado)).as(texto(marcado)).isEqualTo(201);
		assertThat(corpo(marcado).get("contato").get("faltas_12_meses").asInt()).isEqualTo(2);

		var daConversa = corpo(get(soVer, "/compromissos?conversa_id=" + ana));
		assertThat(daConversa.get(0).get("contato").get("faltas_12_meses").asInt()).as("Ana: 2 nos últimos 12 meses (a de agosto de 2025 não conta)")
				.isEqualTo(2);
		var doPeriodo = corpo(get(soVer, "/compromissos?de=2026-10-20&ate=2026-10-20"));
		assertThat(doPeriodo.get(0).get("contato").get("faltas_12_meses").asInt()).isEqualTo(2);
		var semConversa = marcar("2026-10-21T10:00", "Sem conversa");
		assertThat(semConversa.get("contato").get("faltas_12_meses").asInt()).isZero();
	}

	@Test
	void a_rota_pede_a_funcao_agenda_e_recusa_periodo_invalido() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		assertThat(status(get(semFuncao, "/faltas?de=2026-10-01&ate=2026-10-15"))).isEqualTo(403);
		assertThat(status(get(soVer, "/faltas?ate=2026-10-15"))).isEqualTo(422);
		assertThat(status(get(soVer, "/faltas?de=2026-10-15&ate=2026-10-01"))).isEqualTo(422);
		assertThat(status(get(soVer, "/faltas?de=2025-01-01&ate=2026-10-01"))).isEqualTo(422);
		assertThat(status(get(soVer, "/faltas?de=ontem&ate=2026-10-01"))).isEqualTo(422);
		assertThat(status(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"))).isEqualTo(200);
	}
}
