package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;

/** CA01.6: GET /api/logs/origens. */
class OrigensDeLogsTest extends TesteBase {

	private static final DateTimeFormatter MS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	private String dias(int diasAtras) {
		return RelogioDeTeste.INICIO.minusDays(diasAtras).format(MS);
	}

	@Test
	void ca01_6_origens_distintas_dos_ultimos_7_dias_em_ordem() {
		semear(dias(8), "INFO", "velha.origem", "m");
		semear(dias(6), "INFO", "b.origem", "m");
		semear(dias(0), "INFO", "a.origem", "m");
		semear(dias(0), "ERROR", "a.origem", "m2");
		semear(dias(0), "INFO", "\u00e1.acentuada", "m3");
		var r = chamar(pedido("/api/logs/origens", tokenDoDono()));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"itens\":[\"a.origem\",\"b.origem\",\"\u00e1.acentuada\"]}");
	}

	@Test
	void ca01_6_a_borda_de_7_dias_inclui_exatamente_7_dias() {
		semear(dias(7), "INFO", "na.borda", "m");
		semear(RelogioDeTeste.INICIO.minusDays(7).minusNanos(1_000_000).format(MS), "INFO", "fora", "m");
		assertThat(corpo(chamar(pedido("/api/logs/origens", tokenDoDono()))).get("itens").toString())
				.isEqualTo("[\"na.borda\"]");
	}

	@Test
	void ca01_6_vazio_e_limite_de_500() {
		var vazio = chamar(pedido("/api/logs/origens", tokenDoDono()));
		assertThat(corpo(vazio).toString()).isEqualTo("{\"itens\":[]}");
		var linhas = new ArrayList<Object[]>();
		for (int i = 0; i < 700; i++) {
			linhas.add(new Object[]{dias(0), String.format("o%04d", i)});
		}
		for (var l : linhas) {
			jdbc.sql("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem) VALUES (?, 'INFO', ?, 'm')").params(l)
					.update();
		}
		assertThat(corpo(chamar(pedido("/api/logs/origens", tokenDoDono()))).get("itens")).hasSize(500);
	}

	@Test
	void ca01_6_a_janela_anda_com_o_relogio() {
		semear(dias(6), "INFO", "b.origem", "m");
		relogio.avancar(java.time.Duration.ofDays(2));
		assertThat(corpo(chamar(pedido("/api/logs/origens", tokenDoDono()))).get("itens")).isEmpty();
	}
}
