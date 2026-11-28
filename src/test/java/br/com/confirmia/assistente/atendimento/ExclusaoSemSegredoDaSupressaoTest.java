package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

/** Sem o segredo (retomada desligada) a exclusão por titular nunca falha: grava o sha256: de antes e loga um WARN sem o jid. */
@TestPropertySource(properties = {"assistente.retomada.ativo=false", "assistente.retomada.supressao.segredo="})
@ExtendWith(OutputCaptureExtension.class)
@Timeout(240)
class ExclusaoSemSegredoDaSupressaoTest extends BaseDoAtendimento {

	@Test
	void sem_segredo_a_exclusao_grava_sha256_loga_warn_sem_o_jid_e_nao_falha(CapturedOutput saida) {
		relogio.definir(LocalDateTime.of(2026, 11, 20, 4, 0, 0));
		semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', '2024-01-01T00:00:00')").params(numA, CLI)
				.update();
		retencao.apagarTitular(numA, CLI);
		assertThat(jdbc.sql("SELECT jid FROM contato_sem_retomada").query(String.class).single()).isEqualTo(HashDaSupressao.valorAntigo(CLI));
		assertThat(contar("conversa", "jid = ?", CLI)).isZero();
		assertThat(saida.getAll()).contains("RETOMADA_SUPRESSAO_SEGREDO ausente").doesNotContain(CLI).doesNotContain(CLI_TEL);
	}
}
