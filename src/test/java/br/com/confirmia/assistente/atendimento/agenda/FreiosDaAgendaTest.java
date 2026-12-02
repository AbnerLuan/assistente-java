package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;

/**
 * CAG5.3 (D11): 100 compromissos para amanhã no mesmo número com o teto de 40 (o padrão): saem 40, espaçados de 45 a 180 s pelo relógio injetado, todos entre a hora da confirmação e as
 * 20:00; os 60 que sobram ficam {@code pulada} por teto e o aviso do limite sai uma vez no grupo, com as 30 linhas e o "e mais". CAG5.11: o espaçamento é compartilhado com a retomada.
 */
class FreiosDaAgendaTest extends BaseDaConfirmacao {

	@Test
	void cag5_3_cem_para_amanha_com_teto_40_saem_40_espacados_e_os_60_pulados_avisam_o_grupo_uma_vez() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 100; i++) {
			String telefone = String.format("55319%08d", 70000000 + i);
			ids.add(compromisso("Pessoa " + String.format("%03d", i), telefone, null, sexta(9, 0).plus(Duration.ofMinutes(i)), "marcado"));
		}
		Instant seisDaTarde = relogio.instant().minus(Duration.ofMinutes(1));
		int enviadas = 0;
		// de 17:00 até as 20:00 de minuto em minuto; depois, uma volta para o fechamento da janela
		for (int minuto = 0; minuto <= 181; minuto++) {
			enviadas += laco.voltarEmCadaCliente();
			relogio.avancar(Duration.ofSeconds(60));
		}
		assertThat(enviadas).isEqualTo(40);

		var enviadasEm = jdbc.sql("SELECT enviada_em FROM agenda_envio WHERE tipo = 'confirmacao' AND estado = 'enviada' ORDER BY enviada_em")
				.query((rs, i) -> rs.getTimestamp("enviada_em").toInstant()).list();
		assertThat(enviadasEm).hasSize(40);
		assertThat(enviadasEm.getFirst()).isAfter(seisDaTarde);
		assertThat(enviadasEm.getLast()).isBefore(emSp(15, 20, 0));
		for (int i = 1; i < enviadasEm.size(); i++) {
			long folga = Duration.between(enviadasEm.get(i - 1), enviadasEm.get(i)).toSeconds();
			assertThat(folga).as("espaço entre a %dª e a %dª", i, i + 1).isBetween(45L, 240L);
		}
		assertThat(
				jdbc.sql("SELECT count(*) FROM agenda_envio WHERE tipo = 'confirmacao' AND estado = 'pulada' AND motivo = 'teto'").query(Long.class).single())
				.isEqualTo(60);
		var grupo = enviadasAo(GRUPO_INTERNO);
		assertThat(grupo).as("o aviso do limite sai uma vez").hasSize(1);
		String aviso = grupo.getFirst();
		assertThat(aviso).startsWith("Não enviei 60 confirmações de amanhã (limite diário do WhatsApp):").endsWith("e mais 30, veja no painel");
		assertThat(aviso.lines().count()).as("cabeçalho, 30 linhas e o e mais").isEqualTo(32);
		assertThat(aviso).doesNotContain("55319");
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'teto'").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void cag5_11_com_a_retomada_enviada_ha_20_s_pelo_mesmo_numero_a_confirmacao_espera() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		long outra = conversaDe(CLI2, "Beto");
		semearAg("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em, enviada_em) VALUES (" + outra + ", '"
				+ relogio.instant().minus(Duration.ofDays(1)) + "', 1, 'enviada', '" + relogio.instant().minusSeconds(20) + "', '"
				+ relogio.instant().minusSeconds(20) + "')");

		assertThat(laco.voltarEmCadaCliente()).as("20 s depois da retomada: espera").isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(passarEVoltar(30)).as("50 s depois: sai").isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}

	@Test
	void antes_da_hora_da_confirmacao_e_fora_da_janela_nada_sai() {
		long conversa = conversaDe(CLI, "Ana");
		compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 15, 16, 59));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 15, 7, 59));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
	}
}
