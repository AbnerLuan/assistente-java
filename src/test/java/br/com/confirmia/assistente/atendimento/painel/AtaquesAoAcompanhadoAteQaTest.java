package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * QA do lote 3 (spec X, DXL3.2): ataques à gravação do término do acompanhado. Limites do relógio (virada de ano, ano bissexto, fim do dia), corpo malformado, tentativa de gravar a
 * data pelo corpo, e corrida entre duas gravações do mesmo número. Relógio fixo; nenhum dado real.
 */
class AtaquesAoAcompanhadoAteQaTest extends BaseDoPainelDoAtendimento {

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

	private void ligarEm(LocalDateTime quando) {
		config(numA, "modo", "ia_primeiro");
		relogio.definir(quando);
		tokenDoDono = tokenDoDono();
		assertThat(put(url(), "{\"modo\":\"sombra\"}").status()).isEqualTo(200);
	}

	/** Limite: o último segundo do ano e o dia 29 de fevereiro somam exatamente 7 dias de calendário. */
	@Test
	void qa_cax11_1_ligar_na_virada_do_ano_e_em_ano_bissexto_soma_sete_dias_exatos() {
		ligarEm(LocalDateTime.of(2026, 12, 28, 23, 59, 59));
		assertThat(ate()).startsWith("2027-01-04T23:59:59");
		ligarEm(LocalDateTime.of(2028, 2, 25, 0, 0, 0));
		put(url(), "{\"modo\":\"desligado\"}");
		ligarEm(LocalDateTime.of(2028, 2, 25, 0, 0, 0));
		assertThat(ate()).startsWith("2028-03-03T00:00:00");
	}

	/** Limite: ligar e desligar e ligar no mesmo segundo grava de novo a mesma data (nada acumula). */
	@Test
	void qa_cax11_1_ligar_desligar_ligar_no_mesmo_instante_nao_acumula() {
		ligarEm(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		put(url(), "{\"modo\":\"ia_primeiro\"}");
		assertThat(ate()).isNull();
		put(url(), "{\"modo\":\"sombra\"}");
		assertThat(ate()).startsWith("2026-12-15T10:00:00");
	}

	/** O término nunca vem do corpo: a coluna não é aceita no PUT da equipe e, junto com o modo, o servidor decide a data. */
	@Test
	void qa_cax11_1_acompanhado_ate_no_corpo_nao_e_aceito() {
		config(numA, "modo", "ia_primeiro");
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		tokenDoDono = tokenDoDono();
		var sozinho = put(url(), "{\"acompanhado_ate\":\"2099-01-01T00:00:00\"}");
		assertThat(sozinho.status()).as(sozinho.corpo()).isBetween(400, 499);
		assertThat(ate()).isNull();
		var junto = put(url(), "{\"modo\":\"sombra\",\"acompanhado_ate\":\"2099-01-01T00:00:00\"}");
		assertThat(junto.status()).as(junto.corpo()).isBetween(400, 499);
		assertThat(modo()).as("o PUT recusado não muda nada").isEqualTo("ia_primeiro");
		assertThat(ate()).isNull();
	}

	/** Modo malformado (maiúscula, espaço, nulo, número, vazio, lista): 4xx e nenhum estado inconsistente (sombra sem data, ou data fora de sombra). */
	@Test
	void qa_cax11_1_modo_malformado_nao_deixa_estado_inconsistente() {
		ligarEm(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		String data = ate();
		for (String corpo : new String[]{"{\"modo\":\"Sombra\"}", "{\"modo\":\"sombra \"}", "{\"modo\":\"SOMBRA\"}", "{\"modo\":null}", "{\"modo\":1}",
				"{\"modo\":\"\"}", "{\"modo\":[\"sombra\"]}", "{\"modo\":\"sômbra\"}", "{\"modo\":{\"x\":1}}", "{\"modo\":true}"}) {
			var r = put(url(), corpo);
			assertThat(r.status()).as(corpo + " -> " + r.corpo()).isBetween(400, 499);
			assertThat(modo()).as(corpo).isEqualTo("sombra");
			assertThat(ate()).as(corpo).isEqualTo(data);
		}
		put(url(), "{\"modo\":\"ia_primeiro\"}");
		for (String corpo : new String[]{"{\"modo\":\"Sombra\"}", "{\"modo\":null}", "{\"modo\":\"\"}", "{\"modo\":\"sombra \"}"}) {
			var r = put(url(), corpo);
			assertThat(r.status()).as(corpo + " -> " + r.corpo()).isBetween(400, 499);
			assertThat(modo()).as(corpo).isEqualTo("ia_primeiro");
			assertThat(ate()).as(corpo).isNull();
		}
	}

	/** Um PUT recusado por outro campo inválido, junto com modo=sombra, não deixa a data gravada (a gravação é uma só). */
	@Test
	void qa_cax11_1_put_recusado_com_modo_sombra_nao_grava_a_data() {
		config(numA, "modo", "ia_primeiro");
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		tokenDoDono = tokenDoDono();
		var r = put(url(), "{\"modo\":\"sombra\",\"agrupamento_s\":-5}");
		assertThat(r.status()).as(r.corpo()).isBetween(400, 499);
		assertThat(modo()).isEqualTo("ia_primeiro");
		assertThat(ate()).isNull();
	}

	/** Corrida: dois PUTs "sombra" ao mesmo tempo a partir de outro modo: termina em sombra com UMA data de agora + 7 dias, nunca nula. */
	@Test
	void qa_cax11_1_duas_ligacoes_ao_mesmo_tempo_deixam_uma_data_valida() throws Exception {
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		var pool = Executors.newFixedThreadPool(2);
		try {
			for (int rodada = 0; rodada < 20; rodada++) {
				config(numA, "modo", "ia_primeiro");
				jdbc.sql("UPDATE atendimento_config SET acompanhado_ate = NULL WHERE numero_id = ?").param(numA).update();
				var a = pool.submit(
						ContextoDoCliente.propagar((java.util.concurrent.Callable<Object>) () -> configs.atualizarConfig(numA, Map.of("modo", "sombra"))));
				var b = pool.submit(ContextoDoCliente
						.propagar((java.util.concurrent.Callable<Object>) () -> configs.atualizarConfig(numA, Map.of("modo", "sombra", "agrupamento_s", 9))));
				a.get();
				b.get();
				assertThat(modo()).isEqualTo("sombra");
				assertThat(ate()).as("rodada " + rodada).startsWith("2026-12-15T10:00:00");
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** Corrida entre a gravação do painel que mantém sombra (outro campo) e a que sai de sombra: nunca sobra data fora de sombra. */
	@Test
	void qa_cax11_1_editar_outro_campo_e_sair_de_sombra_ao_mesmo_tempo() throws Exception {
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		var pool = Executors.newFixedThreadPool(2);
		try {
			for (int rodada = 0; rodada < 20; rodada++) {
				config(numA, "modo", "sombra");
				jdbc.sql("UPDATE atendimento_config SET acompanhado_ate = now() WHERE numero_id = ?").param(numA).update();
				var editar = pool.submit(
						ContextoDoCliente.propagar((java.util.concurrent.Callable<Object>) () -> configs.atualizarConfig(numA, Map.of("agrupamento_s", 11))));
				var sair = pool.submit(
						ContextoDoCliente.propagar((java.util.concurrent.Callable<Object>) () -> configs.atualizarConfig(numA, Map.of("modo", "desligado"))));
				editar.get();
				sair.get();
				assertThat(modo()).isEqualTo("desligado");
				assertThat(ate()).as("rodada " + rodada).isNull();
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** O término não depende de o número estar na lista: a gravação num número sem linha de config cria a linha e a data. */
	@Test
	void qa_cax11_1_numero_sem_linha_de_config_ganha_data_ao_ligar() {
		relogio.definir(LocalDateTime.of(2026, 12, 8, 10, 0, 0));
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numA).update();
		configs.atualizarConfig(numA, Map.of("modo", "sombra"));
		assertThat(modo()).isEqualTo("sombra");
		assertThat(ate()).startsWith("2026-12-15T10:00:00");
	}
}
