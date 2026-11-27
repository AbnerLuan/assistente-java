package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * CAV.14 no contexto do Spring (a subida de verdade, não só o construtor): um modelo malformado derruba o contexto, o modelo de verdade sobe. E o perfil
 * PESSOAL: mesmo com a chave ligada nenhum bean da fatia existe e as rotas não existem.
 */
class SubidaEPerfilDoNichoTest {

	@Configuration
	@EnableConfigurationProperties(PropriedadesDoNicho.class)
	@Import(ModelosDeNicho.class)
	static class SoOsModelos {
	}

	private ApplicationContextRunner runner(String local) {
		return new ApplicationContextRunner().withUserConfiguration(SoOsModelos.class).withPropertyValues("assistente.perfil=ATENDIMENTO",
				"assistente.modelo-de-nicho.ativo=true", "assistente.modelo-de-nicho.local=" + local);
	}

	@ParameterizedTest
	@ValueSource(strings = {"json-invalido", "sem-versao", "versao-zero", "nicho-diferente-da-pasta", "regras-vazia", "retomada-com-link",
			"retomada-nao-e-lista",
			"arquivo-faltando"})
	void VE_CAV14_a_subida_do_contexto_falha_alto_com_modelo_malformado(String caso) {
		runner("classpath*:nichos-malformados/" + caso).run(contexto -> {
			assertThat(contexto).hasFailed();
			assertThat(contexto.getStartupFailure()).hasStackTraceContaining("modelo de nicho 'estetica'");
		});
	}

	@Test
	void VE_CAV14_o_modelo_de_verdade_sobe_o_contexto() {
		runner("classpath*:nichos").run(contexto -> {
			assertThat(contexto).hasNotFailed().hasSingleBean(ModelosDeNicho.class);
			assertThat(contexto.getBean(ModelosDeNicho.class).modelo("estetica")).isPresent();
		});
	}

	@Test
	void VE_CAV14_o_perfil_pessoal_nao_tem_o_bean_da_fatia_mesmo_com_a_chave_ligada() {
		new ApplicationContextRunner().withUserConfiguration(SoOsModelos.class)
				.withPropertyValues("assistente.perfil=PESSOAL", "assistente.modelo-de-nicho.ativo=true",
						"assistente.modelo-de-nicho.local=classpath*:nichos-malformados/json-invalido")
				.run(contexto -> {
					assertThat(contexto).hasNotFailed().doesNotHaveBean(ModelosDeNicho.class);
				});
	}
}
