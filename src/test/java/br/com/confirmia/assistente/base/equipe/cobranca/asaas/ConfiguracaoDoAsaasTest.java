package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import br.com.confirmia.assistente.base.config.Segredos;

/**
 * Spec A, D13, CAA.16: a subida recusa chave de sandbox com a URL de produção (e o contrário) e o Asaas ligado sem chave, com mensagem clara que cita só o prefixo, nunca a chave;
 * com o Asaas desligado nada sobe e nenhum cliente HTTP existe. A chave é sintética.
 */
class ConfiguracaoDoAsaasTest {

	private static final String CHAVE_DO_SANDBOX = "$aact_hmlg_000000000000SEGREDO-SINTETICO-DO-SANDBOX";
	private static final String CHAVE_DE_PRODUCAO = "$aact_prod_000000000000SEGREDO-SINTETICO-DE-PRODUCAO";

	private final ApplicationContextRunner contexto = new ApplicationContextRunner()
			.withUserConfiguration(Segredos.class, ConfigDoAsaas.class, ClienteDoAsaas.class)
			.withInitializer(c -> c.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance()))
			.withPropertyValues("assistente.perfil=ATENDIMENTO", "assistente.cobranca.asaas.prazo=2s");

	private static String causaRaiz(Throwable erro) {
		Throwable t = erro;
		while (t.getCause() != null) {
			t = t.getCause();
		}
		return t.getMessage();
	}

	@Test
	void caa16_chave_do_sandbox_com_a_url_de_producao_nao_sobe_e_a_mensagem_cita_so_o_prefixo() {
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=https://api.asaas.com/v3",
				"assistente.cobranca.asaas.api-key=" + CHAVE_DO_SANDBOX)
				.run(c -> {
					assertThat(c).hasFailed();
					String mensagem = causaRaiz(c.getStartupFailure());
					assertThat(mensagem).contains("$aact_hmlg_").contains("produção").doesNotContain("SEGREDO-SINTETICO");
				});
	}

	@Test
	void caa16_chave_de_producao_com_a_url_do_sandbox_nao_sobe() {
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=https://api-sandbox.asaas.com/v3",
				"assistente.cobranca.asaas.api-key=" + CHAVE_DE_PRODUCAO).run(c -> {
					assertThat(c).hasFailed();
					assertThat(causaRaiz(c.getStartupFailure())).contains("$aact_prod_").contains("sandbox").doesNotContain("SEGREDO-SINTETICO");
				});
	}

	@Test
	void caa16_ligado_sem_chave_ou_sem_url_nao_sobe_e_a_mensagem_diz_o_que_falta() {
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=https://api-sandbox.asaas.com/v3").run(c -> {
			assertThat(c).hasFailed();
			assertThat(causaRaiz(c.getStartupFailure())).contains("ASAAS_API_KEY");
		});
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.api-key=" + CHAVE_DO_SANDBOX).run(c -> {
			assertThat(c).hasFailed();
			assertThat(causaRaiz(c.getStartupFailure())).contains("asaas.url").doesNotContain("SEGREDO-SINTETICO");
		});
	}

	@Test
	void caa16_as_combinacoes_certas_sobem_e_a_chave_com_cifrao_chega_inteira() {
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=https://api-sandbox.asaas.com/v3",
				"assistente.cobranca.asaas.api-key=" + CHAVE_DO_SANDBOX).run(c -> {
					assertThat(c).hasNotFailed().hasSingleBean(ClienteDoAsaas.class);
					assertThat(c.getBean(ConfigDoAsaas.class).chave()).as("o comprimento lido é o esperado, sem imprimir a chave")
							.hasSize(CHAVE_DO_SANDBOX.length());
				});
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=https://api.asaas.com/v3",
				"assistente.cobranca.asaas.api-key=" + CHAVE_DE_PRODUCAO).run(c -> assertThat(c).hasNotFailed());
		contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=http://127.0.0.1:9/v3",
				"assistente.cobranca.asaas.api-key=" + CHAVE_DO_SANDBOX)
				.run(c -> assertThat(c).as("loopback dos testes: nenhuma das duas URLs").hasNotFailed());
	}

	@Test
	void caa16_com_o_asaas_desligado_sobe_sem_chave_e_nenhum_cliente_http_existe() {
		contexto.run(c -> {
			assertThat(c).hasNotFailed();
			assertThat(c).doesNotHaveBean(ClienteDoAsaas.class);
			assertThat(c.getBean(ConfigDoAsaas.class).ativo()).isFalse();
		});
		contexto.withPropertyValues("assistente.cobranca.asaas.api-key=" + CHAVE_DO_SANDBOX, "assistente.cobranca.asaas.url=https://api.asaas.com/v3")
				.run(c -> {
					assertThat(c).as("desligado, a conferência nem roda").hasNotFailed();
					assertThat(c).doesNotHaveBean(ClienteDoAsaas.class);
				});
	}

	@Test
	void a_url_precisa_terminar_em_v3_e_o_webhook_ligado_exige_o_asaas_ligado() {
		for (String url : new String[]{"https://api.asaas.com", "https://api.asaas.com/", "https://api-sandbox.asaas.com/v2",
				"https://api.asaas.com/v3/payments"}) {
			contexto.withPropertyValues("assistente.cobranca.asaas.ativo=true", "assistente.cobranca.asaas.url=" + url,
					"assistente.cobranca.asaas.api-key=" + CHAVE_DE_PRODUCAO)
					.run(c -> {
						assertThat(c).as(url).hasFailed();
						assertThat(causaRaiz(c.getStartupFailure())).contains("/v3").doesNotContain("SEGREDO-SINTETICO");
					});
		}
		contexto.withPropertyValues("assistente.cobranca.webhook.ativo=true").run(c -> {
			assertThat(c).hasFailed();
			assertThat(causaRaiz(c.getStartupFailure())).contains("webhook.ativo").contains("asaas.ativo");
		});
		contexto.withPropertyValues("assistente.cobranca.webhook.ativo=true", "assistente.cobranca.asaas.ativo=true",
				"assistente.cobranca.asaas.url=https://api.asaas.com/v3",
				"assistente.cobranca.asaas.api-key=" + CHAVE_DE_PRODUCAO).run(c -> assertThat(c).hasNotFailed());
	}
}
