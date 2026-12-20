package br.com.confirmia.assistente.canal.meta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import br.com.confirmia.assistente.base.config.Segredos;

/** CAMETA.15 (trava do loopback) e a leitura da chave de cifra (CAMETA.11): sem profile test a URL é livre; no profile test fora do loopback a subida falha, sem citar segredo. */
class MetaPropertiesTest {

	private final ApplicationContextRunner contexto = new ApplicationContextRunner().withUserConfiguration(Segredos.class, MetaProperties.class);

	private static String causaRaiz(Throwable erro) {
		Throwable t = erro;
		while (t.getCause() != null) {
			t = t.getCause();
		}
		return t.getMessage();
	}

	@Test
	void camet15_no_profile_test_a_url_fora_do_loopback_nao_sobe() {
		contexto.withPropertyValues("spring.profiles.active=test", "assistente.meta.graph-url=https://graph.facebook.com").run(c -> {
			assertThat(c).hasFailed();
			assertThat(causaRaiz(c.getStartupFailure())).contains("assistente.meta.graph-url").contains("loopback");
		});
	}

	@Test
	void camet15_no_profile_test_o_loopback_sobe_e_a_base_leva_a_versao() {
		contexto.withPropertyValues("spring.profiles.active=test", "assistente.meta.graph-url=http://127.0.0.1:9/", "assistente.meta.graph-versao=v27.0")
				.run(c -> {
					assertThat(c).hasNotFailed();
					assertThat(c.getBean(MetaProperties.class).graphBase()).isEqualTo("http://127.0.0.1:9/v27.0");
					assertThat(c.getBean(MetaProperties.class).ativo()).isFalse();
				});
	}

	@Test
	void camet15_fora_do_profile_test_a_url_padrao_da_meta_sobe() {
		contexto.run(c -> assertThat(c.getBean(MetaProperties.class).graphBase()).isEqualTo("https://graph.facebook.com/v27.0"));
	}

	@Test
	void chave_de_cifra_precisa_de_32_bytes_em_base64_e_a_mensagem_nao_cita_o_valor() {
		String boa = Base64.getEncoder().encodeToString(new byte[32]);
		contexto.withPropertyValues("assistente.meta.chave-cifra=" + boa).run(c -> assertThat(c.getBean(MetaProperties.class).chaveDeCifra()).hasSize(32));
		contexto.withPropertyValues("assistente.meta.chave-cifra=" + Base64.getEncoder().encodeToString(new byte[16])).run(c -> {
			try {
				c.getBean(MetaProperties.class).chaveDeCifra();
				org.junit.jupiter.api.Assertions.fail("deveria recusar 16 bytes");
			}
			catch (IllegalStateException esperado) {
				assertThat(esperado.getMessage()).contains("32 bytes");
			}
		});
	}
}
