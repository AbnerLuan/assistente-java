package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.TestPropertySource;

/**
 * Base dos testes do laco e do desligamento da {@code RotinaDaCentral} (CA11b.13): contexto proprio com
 * {@code assistente.central.tarefas-de-fundo=true} (o laco real nao pode sobreviver em cache e rodar no meio de outras classes:
 * cada filha leva {@code @DirtiesContext(AFTER_CLASS)}). A rotina sobe sozinha no contexto; o setup a para e zera as falsas, e
 * cada teste a religa com {@code start()} (premissa: reiniciavel, como o {@code DisparoDeLembretes} da spec 08).
 *
 * <p>
 * Propriedades assumidas (D9: "prazo configuravel no teste"): {@code assistente.central.intervalo-das-voltas} (Duration, padrao
 * 60s) e {@code assistente.central.prazo-no-desligamento} (Duration, padrao 20s).
 */
@TestPropertySource(properties = { "assistente.central.tarefas-de-fundo=true", "assistente.central.intervalo-das-voltas=1500ms" })
abstract class BaseDaRotinaViva extends BaseDaRotina {

	@BeforeEach
	void quietarOLaco() {
		assertThat(rotina).as("RotinaDaCentral (PESSOAL, configurada, tarefas de fundo ligadas)").isNotNull();
		rotina.stop();
		central.zerar();
		falsa.zerar();
		central.regra(falsa::atender);
		resultadosDeEnvio();
	}

	@AfterEach
	void pararOLaco() {
		if (rotina != null) {
			rotina.stop();
		}
	}
}
