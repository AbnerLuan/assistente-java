package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/**
 * Spec X lote 3, CAX11.1 e CAX11.3 (DXL3.2): o término previsto do acompanhado. Liga em 08/12 10:00 (relógio fixo): 15/12 10:00; manter {@code sombra} não mexe na data;
 * sair de {@code sombra} limpa; a cópia de configuração do cliente nunca coloca um número em {@code sombra}; passada a data o modo segue o mesmo (nada o muda sozinho).
 */
class AcompanhadoAteTest extends BaseDoPainelDoAtendimento {

	private String url() {
		return "/numeros/" + numA + "/config";
	}

	private String ate() {
		var linhas = jdbc.sql("SELECT acompanhado_ate FROM atendimento_config WHERE numero_id = ?").param(numA).query().listOfRows();
		Object v = linhas.getFirst().get("acompanhado_ate");
		return v == null ? null : v.toString();
	}

	private String modo() {
		return jdbc.sql("SELECT modo FROM atendimento_config WHERE numero_id = ?").param(numA).query(String.class).single();
	}

	@Test
	void cax11_1_ligar_grava_agora_mais_sete_dias_manter_nao_mexe_e_desligar_limpa() {
		config(numA, "modo", "ia_primeiro");
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		tokenDoDono = tokenDoDono();
		assertThat(ate()).isNull();

		assertThat(put(url(), "{\"modo\":\"sombra\"}").status()).isEqualTo(200);
		assertThat(ate()).startsWith("2026-12-15T10:00:00");

		// um PUT que mantém sombra, mais tarde, não muda a data
		relogio.definir(LocalDateTime.of(2026, 12, 10, 18, 30, 0));
		tokenDoDono = tokenDoDono();
		assertThat(put(url(), "{\"modo\":\"sombra\",\"agrupamento_s\":9}").status()).isEqualTo(200);
		assertThat(put(url(), "{\"agrupamento_s\":10}").status()).isEqualTo(200);
		assertThat(ate()).startsWith("2026-12-15T10:00:00");

		assertThat(put(url(), "{\"modo\":\"ia_primeiro\"}").status()).isEqualTo(200);
		assertThat(ate()).isNull();

		// de novo, pela segunda vez: a data é a de agora
		assertThat(put(url(), "{\"modo\":\"sombra\"}").status()).isEqualTo(200);
		assertThat(ate()).startsWith("2026-12-17T18:30:00");
		assertThat(put(url(), "{\"modo\":\"desligado\"}").status()).isEqualTo(200);
		assertThat(ate()).isNull();
	}

	@Test
	void cax11_3_passada_a_data_o_modo_continua_sombra_e_nenhuma_tarefa_o_muda() throws Exception {
		config(numA, "modo", "ia_primeiro");
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		tokenDoDono = tokenDoDono();
		assertThat(put(url(), "{\"modo\":\"sombra\"}").status()).isEqualTo(200);
		String data = ate();

		relogio.definir(LocalDateTime.of(2027, 1, 20, 10, 0, 0));
		tokenDoDono = tokenDoDono();
		assertThat(get(url()).json().get("modo").asString()).isEqualTo("sombra");
		assertThat(modo()).isEqualTo("sombra");
		assertThat(ate()).isEqualTo(data);

		// nenhum código de produção troca o modo de uma configuração fora da gravação do painel (ConfigDoAtendimento) e do cliente
		try (var arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path p : arquivos.filter(f -> f.toString().endsWith(".java")).toList()) {
				String texto = Files.readString(p);
				if (p.getFileName().toString().equals("ConfigDoAtendimento.java")) {
					continue;
				}
				assertThat(texto).as(p.toString()).doesNotContainPattern("(?i)UPDATE\s+atendimento_config\s+SET\s+modo");
			}
		}
	}

	@Test
	void cax11_1_a_lista_de_modos_da_equipe_traz_o_termino_por_numero() {
		config(numA, "modo", "ia_primeiro");
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		tokenDoDono = tokenDoDono();
		put(url(), "{\"modo\":\"sombra\"}");
		var modos = get("/modos").json();
		boolean achou = false;
		for (var n : modos) {
			if (n.get("numero_id").asLong() == numA) {
				assertThat(n.get("acompanhado_ate").asString()).startsWith("2026-12-15T10:00:00");
				achou = true;
			}
			else {
				assertThat(n.has("acompanhado_ate")).isTrue();
			}
		}
		assertThat(achou).isTrue();
	}

	/** Corrida: o término é decidido no próprio UPDATE, então entrar e sair de sombra ao mesmo tempo nunca deixa sombra sem data nem fora de sombra com data. */
	@Test
	void cax11_1_entrar_e_sair_de_sombra_ao_mesmo_tempo_nunca_deixa_sombra_sem_data() throws Exception {
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			for (int rodada = 0; rodada < 25; rodada++) {
				config(numA, "modo", rodada % 2 == 0 ? "ia_primeiro" : "sombra");
				jdbc.sql("UPDATE atendimento_config SET acompanhado_ate = " + (rodada % 2 == 0 ? "NULL" : "now()") + " WHERE numero_id = ?").param(numA)
						.update();
				var entrada = pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar(
						(java.util.concurrent.Callable<Object>) () -> configs.atualizarConfig(numA, java.util.Map.of("modo", "sombra"))));
				var saida = pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar(
						(java.util.concurrent.Callable<Object>) () -> configs.atualizarConfig(numA, java.util.Map.of("modo", "ia_primeiro"))));
				entrada.get();
				saida.get();
				boolean emSombra = "sombra".equals(modo());
				assertThat(ate() != null).as("rodada " + rodada + ": modo " + modo() + " e término " + ate()).isEqualTo(emSombra);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}
}
