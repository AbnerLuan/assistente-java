package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/** CAG8.7 (DG8.8): os indicadores de 30 dias de uma agenda com 3.000 compromissos (cada um com ocupação, mais bloqueios) respondem em menos de 1 s no banco de teste. */
class IndicadoresDesempenhoTest {

	@Test
	void trinta_dias_com_tres_mil_compromissos_respondem_em_menos_de_um_segundo() {
		var t = AgendaDeTeste.nova();
		t.relogio.definir(LocalDateTime.of(2026, 12, 29, 10, 0));
		t.semearConversa(1, 11, "jid-um");
		// 3.000 compromissos em 30 dias (100 por dia, a IA, o painel e o grupo em rodízio), cada um com o criado, e os da IA e do painel com confirmação pedida e confirmada
		t.banco.semearComoDono(t.cliente,
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
						+ "SELECT g, " + t.agendaId + ", " + t.corteId
						+ ", 11, 'Contato', t0 + (g % 30) * interval '1 day' + (g % 100) * interval '5 minutes', "
						+ "t0 + (g % 30) * interval '1 day' + (g % 100) * interval '5 minutes' + interval '30 minutes', "
						+ "(ARRAY['atendido','faltou','marcado','confirmado','cancelado'])[1 + g % 5], (ARRAY['ia','painel','grupo'])[1 + g % 3], now(), now() "
						+ "FROM generate_series(1, 3000) g, (SELECT '2026-11-20 00:00:00-03'::timestamptz AS t0) x",
				// a ocupação da profissional (encaixe: os horários se repetem a cada 300 compromissos) e um bloqueio por dia, que a consulta da ocupação também atravessa
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo, encaixe) SELECT id, " + t.carlaId
						+ ", tstzrange(inicio, fim, '[)'), true FROM agenda_compromisso",
				"INSERT INTO agenda_bloqueio (agenda_id, recurso_id, periodo, motivo, origem, criado_em) SELECT " + t.agendaId + ", " + t.carlaId
						+ ", tstzrange(d, d + interval '2 hours', '[)'), 'Almoço', 'painel', now() FROM generate_series('2026-11-20 12:00:00-03'::timestamptz, '2026-12-19 12:00:00-03'::timestamptz, interval '1 day') d",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) SELECT id, 'criado', origem, inicio - interval '3 days' FROM agenda_compromisso",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) SELECT id, 'confirmacao_pedida', 'sistema', inicio - interval '1 day' FROM agenda_compromisso WHERE id % 2 = 0",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) SELECT id, 'confirmado', 'ia', inicio - interval '20 hours' FROM agenda_compromisso WHERE id % 4 = 0",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) SELECT id, 'cancelado', origem, inicio - interval '2 days' FROM agenda_compromisso WHERE situacao = 'cancelado'");
		var cenario = new CenarioDosIndicadores(t);
		var de = LocalDate.of(2026, 11, 20);
		var ate = LocalDate.of(2026, 12, 19);
		cenario.indicadores.calcular(null, de, ate, CenarioDosIndicadores.REGRA); // aquece o pool e o plano

		long inicio = System.nanoTime();
		var indicadores = cenario.indicadores.calcular(null, de, ate, CenarioDosIndicadores.REGRA);
		var duracao = Duration.ofNanos(System.nanoTime() - inicio);

		assertThat(indicadores.marcados().total()).isPositive();
		assertThat(duracao).as("cálculo dos indicadores de 30 dias").isLessThan(Duration.ofSeconds(1));
	}
}
