package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;

/**
 * CA08.28 com a chave ligada no PESSOAL (contexto próprio, D14): o laço roda e dispara o vencido sozinho, no ciclo de 30 s. O
 * laço real não pode sobreviver em cache e rodar no meio de outras classes (lição da spec 07). Leva até ~35 s de relógio real.
 */
@TestPropertySource(properties = "assistente.lembretes.tarefas-de-fundo=true")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class LembretesTarefasDeFundoLigadasTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	@Test
	void ca08_28_ligada_o_laco_roda_e_dispara_o_vencido_sozinho() {
		assertThat(env.getProperty("assistente.lembretes.tarefas-de-fundo")).isEqualTo("true");
		assertThat(((SmartLifecycle) lembretes).isRunning()).isTrue();
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "sozinho", agoraMais(-60));
		esperarAte(() -> !envios().isEmpty(), 45);
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: sozinho");
		esperarAte(() -> jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(l).query().listOfRows().getFirst()
				.get("disparado_em") != null, 10);
	}
}
