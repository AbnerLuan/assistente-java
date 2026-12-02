package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * CAG3.13 (spec AG3, DAG3.13): os números do Início num cenário fixo com cada situação, origem e dia: total (do dia, não cancelados), confirmados (confirmado e atendido), sem confirmação
 * (marcado do dia), pendentes (de qualquer dia, até 5) e os marcados pela IA nos últimos 7 dias; a agenda desligada diz {@code ativa: false}; a virada do dia segue o fuso da agenda.
 */
class HojeNaAgendaTest extends BaseDoCalendario {

	private long marcarPelaIa(String inicio) {
		var ini = LocalDateTime.parse(inicio).atZone(SP).toInstant();
		return ForaDoContexto.chamar(
				() -> ContextoDoCliente.executar(new IdDoCliente(2), () -> operacoes.marcar(new PedidoDeMarcacao(agendaId, limpeza, null, ini, null, null,
						new PedidoDeMarcacao.Contato(null, "Marcado pela IA", null), Origem.IA, false, false, "", null, Autor.ia()))))
				.id();
	}

	private long pendente(String inicio, String nome) {
		var ini = LocalDateTime.parse(inicio).atZone(SP).toInstant();
		return ForaDoContexto.chamar(
				() -> ContextoDoCliente.executar(new IdDoCliente(2), () -> operacoes.marcar(new PedidoDeMarcacao(agendaId, limpeza, null, ini, null, null,
						new PedidoDeMarcacao.Contato(null, nome, null), Origem.PAINEL, false, true, "", null, new Autor(Origem.PAINEL, 291L)))))
				.id();
	}

	@Test
	void cag3_13_cenario_fixo_com_cada_situacao_origem_e_dia() {
		irPara(LocalDateTime.of(2026, 10, 15, 9, 0));
		long atendido = marcar("2026-10-15T10:00", "A atendido").get("id").asLong();
		long confirmado = marcar("2026-10-15T11:00", "B confirmado").get("id").asLong();
		marcar("2026-10-15T12:00", "C marcado");
		long cancelado = marcar("2026-10-15T13:00", "D cancelado").get("id").asLong();
		long faltou = marcar("2026-10-15T14:00", "E faltou").get("id").asLong();
		marcar("2026-10-16T10:00", "F amanha");
		pendente("2026-10-16T11:00", "P1 pendente");
		pendente("2026-10-20T11:00", "P2 pendente");
		long iaRecente = marcarPelaIa("2026-10-19T10:00");
		long iaAntiga = marcarPelaIa("2026-10-19T14:00");
		comoSuperusuarioExecutar("UPDATE agenda_compromisso SET criado_em = criado_em - interval '8 days' WHERE id = " + iaAntiga);

		irPara(LocalDateTime.of(2026, 10, 15, 15, 0));
		assertThat(status(post(recepcao, "/compromissos/" + atendido + "/atendido", null))).isEqualTo(200);
		assertThat(status(post(recepcao, "/compromissos/" + confirmado + "/confirmar", null))).isEqualTo(200);
		assertThat(status(post(recepcao, "/compromissos/" + cancelado + "/cancelar", "{\"avisar_contato\":false}"))).isEqualTo(200);
		assertThat(status(post(recepcao, "/compromissos/" + faltou + "/falta", null))).isEqualTo(200);

		var h = corpo(get(soVer, "/hoje"));
		assertThat(h.get("data").asString()).isEqualTo("2026-10-15");
		assertThat(h.get("ativa").asBoolean()).isTrue();
		assertThat(h.get("total").asInt()).as("do dia, sem o cancelado: atendido, confirmado, marcado e faltou").isEqualTo(4);
		assertThat(h.get("confirmados").asInt()).as("confirmado + atendido").isEqualTo(2);
		assertThat(h.get("sem_confirmacao").asInt()).as("marcado do dia").isEqualTo(1);
		assertThat(h.get("pendentes").get("total").asInt()).as("pendentes de qualquer dia").isEqualTo(2);
		assertThat(h.get("pendentes").get("itens")).hasSize(2);
		var primeiro = h.get("pendentes").get("itens").get(0);
		assertThat(primeiro.get("contato_nome").asString()).isEqualTo("P1 pendente");
		assertThat(primeiro.get("servico_nome").asString()).isEqualTo("Limpeza de pele");
		assertThat(primeiro.get("data_local").asString()).isEqualTo("2026-10-16");
		assertThat(primeiro.get("hora_local").asString()).isEqualTo("11:00");
		assertThat(primeiro.get("inicio").asString()).isEqualTo("2026-10-16T11:00:00-03:00");
		assertThat(h.get("marcados_pela_ia_7_dias").asInt()).as("a de 8 dias atrás não conta").isEqualTo(1);
		assertThat(iaRecente).isPositive();
	}

	@Test
	void cag3_13_pendentes_mostram_ate_5_mas_o_total_conta_todos_e_a_virada_do_dia_segue_o_fuso() {
		for (int i = 0; i < 7; i++) {
			pendente("2026-10-" + (19 + i) + "T11:00", "P" + i);
		}
		var h = corpo(get(soVer, "/hoje"));
		assertThat(h.get("pendentes").get("total").asInt()).isEqualTo(7);
		assertThat(h.get("pendentes").get("itens")).hasSize(5);
		assertThat(h.get("pendentes").get("itens").get(0).get("contato_nome").asString()).isEqualTo("P0");
		assertThat(h.get("total").asInt()).isEqualTo(0);
		// o dia seguinte, no fuso da agenda, vira à meia-noite de São Paulo
		marcar("2026-10-16T10:00", "Amanha");
		irPara(LocalDateTime.of(2026, 10, 15, 23, 59));
		assertThat(corpo(get(soVer, "/hoje")).get("total").asInt()).isZero();
		irPara(LocalDateTime.of(2026, 10, 16, 0, 1));
		var virou = corpo(get(soVer, "/hoje"));
		assertThat(virou.get("data").asString()).isEqualTo("2026-10-16");
		assertThat(virou.get("total").asInt()).isEqualTo(1);
	}

	@Test
	void cag3_13_agenda_desligada_responde_ativa_false() {
		assertThat(status(post(responsavel, "/desligar", null))).isEqualTo(200);
		assertThat(corpo(get(soVer, "/hoje")).get("ativa").asBoolean()).isFalse();
		assertThat(corpo(get(soVer, "")).get("agenda").get("ativa").asBoolean()).isFalse();
	}
}
