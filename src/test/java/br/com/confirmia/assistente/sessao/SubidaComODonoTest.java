package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * A subida sem a ADMIN_PASSWORD (spec X, CAX.1 a CAX.3), com a aplicação inteira: o dono que já está no banco entra com usuário e senha; o login sem usuário dá 401; a
 * variável, se ainda estiver no ambiente, não é lida; e a subida nunca falha por falta de dono.
 */
@ExtendWith(OutputCaptureExtension.class)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class SubidaComODonoTest {

	private static final String SENHA = "senha-do-dono-de-producao-sintetica-01";

	private static ConfigurableApplicationContext subir(String url, String... extras) {
		var args = new ArrayList<String>();
		args.add("--spring.datasource.url=" + url);
		args.add("--server.port=0");
		args.add("--spring.main.banner-mode=off");
		args.addAll(java.util.List.of(extras));
		return new SpringApplicationBuilder(AssistenteApplication.class).web(WebApplicationType.SERVLET).run(args.toArray(String[]::new));
	}

	private static int login(ConfigurableApplicationContext ctx, String corpo) throws Exception {
		return MockMvcBuilders.webAppContextSetup((org.springframework.web.context.WebApplicationContext) ctx).build()
				.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").contentType("application/json")
						.content(corpo.getBytes(StandardCharsets.UTF_8)))
				.andReturn().getResponse().getStatus();
	}

	private static void criarODono(PostgresDeTeste.Banco banco) throws Exception {
		try (var c = banco.comoDonoNaCamada().getConnection(); var inserir = c.prepareStatement(
				"INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) VALUES ('dono', 'Administrador', ?, 'dono', FALSE, now(), now())")) {
			inserir.setString(1, SenhaScrypt.gerarHash(SENHA));
			inserir.executeUpdate();
		}
	}

	@Test
	void cax3_com_o_dono_no_banco_a_aplicacao_sobe_sem_a_variavel_e_o_dono_entra_com_usuario_e_senha() throws Exception {
		var banco = PostgresDeTeste.migrado();
		criarODono(banco);
		try (var ctx = subir(banco.url())) {
			assertThat(ctx.isRunning()).isTrue();
			assertThat(login(ctx, "{\"usuario\": \"dono\", \"senha\": \"" + SENHA + "\"}")).isEqualTo(200);
			assertThat(login(ctx, "{\"usuario\": \"dono\", \"senha\": \"errada\"}")).isEqualTo(401);
		}
	}

	@Test
	void cax1_o_login_sem_usuario_da_401_mesmo_com_a_senha_certa_do_dono() throws Exception {
		var banco = PostgresDeTeste.migrado();
		criarODono(banco);
		try (var ctx = subir(banco.url())) {
			assertThat(login(ctx, "{\"senha\": \"" + SENHA + "\"}")).isEqualTo(401);
			assertThat(login(ctx, "{\"usuario\": null, \"senha\": \"" + SENHA + "\"}")).isEqualTo(401);
		}
	}

	@Test
	void cax3_a_variavel_que_ainda_estiver_no_ambiente_nao_e_lida_nem_cria_o_dono(CapturedOutput saida) throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (var ctx = subir(banco.url(), "--assistente.admin-password=" + SENHA)) {
			assertThat(ctx.isRunning()).isTrue();
			assertThat(login(ctx, "{\"usuario\": \"dono\", \"senha\": \"" + SENHA + "\"}")).as("a variável não cria dono").isEqualTo(401);
			assertThat(login(ctx, "{\"senha\": \"" + SENHA + "\"}")).isEqualTo(401);
		}
		assertThat(saida.getAll()).doesNotContain(SENHA);
	}

	@Test
	void cax3_banco_novo_sem_dono_e_sem_a_variavel_sobe_e_grita_o_erro(CapturedOutput saida) throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (var ctx = subir(banco.url())) {
			assertThat(ctx.isRunning()).isTrue();
		}
		assertThat(saida.getAll()).contains("Não há dono da equipe");
	}
}
