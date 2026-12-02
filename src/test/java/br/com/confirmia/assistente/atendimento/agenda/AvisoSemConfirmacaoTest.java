package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/**
 * CAG5.6: o aviso "sem confirmação" sai uma vez por dia por número, na hora configurada, só com quem recebeu a confirmação e não confirmou, sem a {@code observacao}; dia sem ninguém
 * pendente não gera aviso.
 */
class AvisoSemConfirmacaoTest extends BaseDaConfirmacao {

	private static final String SENTINELA = "OBSERVACAO-SECRETA-77";

	@Test
	void cag5_6_sai_uma_vez_as_08_30_so_com_quem_recebeu_e_nao_confirmou_e_sem_observacao() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c1 = compromisso("Ana Souza", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(11, 0), "marcado");
		long c3 = compromisso("Carla Dias", null, conversaDe(CLI3, "Carla"), sexta(14, 30), "marcado");
		long c4 = compromissoCriadoEm("Dora", null, null, sexta(16, 0), "marcado", relogio.instant().minus(Duration.ofMinutes(30)));
		semearAg("UPDATE agenda_compromisso SET observacao = '" + SENTINELA + "' WHERE id = " + c1);
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(c2, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(c3, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(c4, "confirmacao")).as("criado há menos de 24 h do início: sem confirmação").isNull();
		// o Beto confirma
		semearAg("UPDATE agenda_compromisso SET situacao = 'confirmado' WHERE id = " + c2);

		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 29));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("antes da hora").isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30));
		laco.voltarEmCadaCliente();
		var grupo = enviadasAo(GRUPO_INTERNO);
		assertThat(grupo).hasSize(1);
		assertThat(grupo.getFirst()).isEqualTo("Ainda sem confirmação hoje:\n10:00 · Ana Souza · Corte\n14:30 · Carla Dias · Corte");
		assertThat(grupo.getFirst()).doesNotContain(SENTINELA).doesNotContain("Beto").doesNotContain("Dora");

		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 30));
		laco.voltarEmCadaCliente();
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("uma vez por dia").hasSize(1);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'sem_confirmacao'").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void cag5_6_dia_sem_ninguem_pendente_nao_gera_aviso() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c1 = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		passarEVoltar(1);
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("enviada");
		semearAg("UPDATE agenda_compromisso SET situacao = 'confirmado' WHERE id = " + c1);
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 45));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).isEmpty();
		assertThat(contarDaAgenda("agenda_aviso_do_dia")).isZero();
	}

	@Test
	void a_hora_do_aviso_e_a_da_agenda() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		semearAg("UPDATE agenda SET aviso_sem_confirmacao_hora = '09:15' WHERE id = 1");
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		passarEVoltar(1);
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 15));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
	}
}
