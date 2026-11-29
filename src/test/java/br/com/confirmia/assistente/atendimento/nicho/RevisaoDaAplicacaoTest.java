package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Achados do code-review da VE na aplicação do modelo: só a equipe aplica (D10, 403 para a clínica), a frase default da V1 conta como vazia e a leitura da
 * config é travada (um PUT /config concorrente não perde o texto da clínica).
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true"})
@Timeout(300)
class RevisaoDaAplicacaoTest extends BaseDoNicho {

	private static final String DEFAULT_DA_V1 = "Vou chamar um atendente para te ajudar, só um momento.";

	@BeforeEach
	void preparar() {
		numeroComoNovo(numA);
	}

	@Test
	void VE_D10_a_clinica_sessao_de_usuario_com_editar_na_config_recebe_403_e_nada_muda() {
		long u = criarUsuario("clinica-ve", Map.of("atendimento_config", "editar"));
		var r = post(ROTA_DO_MODELO.formatted(numA), tokenDoUsuario(u), "{\"nicho\":\"estetica\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(linhaDaConfig(numA).get("nicho")).isNull();
		assertThat(linhaDaConfig(numA).get("ia_instrucoes")).isNull();
		// a equipe (o dono é um membro dela) segue aplicando
		assertThat(status(aplicar(numA, "{\"nicho\":\"estetica\"}"))).isEqualTo(200);
	}

	@Test
	void VE_D10_a_frase_default_da_V1_conta_como_vazia_e_e_trocada_sem_sobrescrever() {
		config(numA, "mensagem_transferencia", DEFAULT_DA_V1);
		var r = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("preenchidos").toString()).contains("mensagem_transferencia");
		assertThat(linhaDaConfig(numA).get("mensagem_transferencia")).isEqualTo(modelos.modelo("estetica").orElseThrow().mensagemTransferencia());
	}

	@Test
	void VE_D10_o_post_e_o_get_mantem_a_ordem_dos_campos_do_contrato() throws Exception {
		var r = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(r.getResponse().getContentAsString()).startsWith("{\"preenchidos\":[")
				.contains("\"nicho\":\"estetica\",\"versao\":" + versaoPublicada + "}");
		assertThat(get(ROTA_DA_LISTA, tokenDoDono()).getResponse().getContentAsString())
				.isEqualTo("[{\"nicho\":\"estetica\",\"versao\":" + versaoPublicada + ",\"nome\":\"Estética\"}]");
	}

	@Test
	void VE_D10_aplicar_sem_sobrescrever_com_um_PUT_de_config_em_andamento_nao_perde_o_texto_da_clinica() throws Exception {
		// "o PUT em andamento": outra transação já gravou o texto da clínica e ainda não commitou (segura a linha)
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection()) {
			c.setAutoCommit(false);
			try (var s = c.createStatement()) {
				s.executeUpdate("UPDATE atendimento_config SET ia_instrucoes = 'Texto da clínica.' WHERE numero_id = " + numA);
			}
			var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
			try {
				var aplicacao = pool.submit(() -> ForaDoContexto.chamar(() -> mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
						.post(ROTA_DO_MODELO.formatted(numA)).header("Authorization", "Bearer " + tokenDoDono()).contentType("application/json")
						.content("{\"nicho\":\"estetica\"}")).andReturn()));
				// espera a aplicação bater na linha travada (nenhuma outra consulta fica esperando um lock agora)
				esperarUmaConsultaNaFilaDoLock(c);
				c.commit();
				assertThat(aplicacao.get(60, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
			}
			finally {
				pool.shutdownNow();
			}
		}
		assertThat(linhaDaConfig(numA).get("ia_instrucoes")).as("o texto da clínica, gravado antes, sobrevive").isEqualTo("Texto da clínica.");
		assertThat(linhaDaConfig(numA).get("nicho")).isEqualTo("estetica");
	}

	private static void esperarUmaConsultaNaFilaDoLock(java.sql.Connection c) throws Exception {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		try (var s = c.createStatement()) {
			while (System.nanoTime() < limite) {
				try (var rs = s.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()")) {
					rs.next();
					if (rs.getLong(1) > 0) {
						return;
					}
				}
				Thread.sleep(50);
			}
		}
		throw new AssertionError("a aplicação não ficou esperando a linha da config");
	}
}
