package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * A subida cria o dono a partir da ADMIN_PASSWORD (spec F4, F4a, D5, CAF4.4 e CAF4.5), com a aplicação inteira: banco novo + a senha = o dono do banco, que entra pelo
 * formulário de sempre; segunda subida sem a senha sobe; banco novo sem a senha não sobe. É o risco principal da F4a: o dono nunca fica trancado fora.
 */
@ExtendWith(OutputCaptureExtension.class)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class SubidaComODonoTest {

	private static final String SENHA = "senha-do-dono-de-producao-sintetica-01";

	private static ConfigurableApplicationContext subir(String url, String senha) {
		// a subida reinicia o logging a partir da configuração; o aviso da ADMIN_PASSWORD tem de estar ligado para o teste conferi-lo
		var args = new ArrayList<String>();
		args.add("--spring.datasource.url=" + url);
		args.add("--server.port=0");
		args.add("--spring.main.banner-mode=off");
		args.add("--assistente.admin-password=" + senha);
		args.add("--logging.level.assistente.equipe.aviso=WARN");
		return new SpringApplicationBuilder(AssistenteApplication.class).web(WebApplicationType.SERVLET).run(args.toArray(String[]::new));
	}

	private static int login(ConfigurableApplicationContext ctx, String corpo) throws Exception {
		return MockMvcBuilders.webAppContextSetup((org.springframework.web.context.WebApplicationContext) ctx).build()
				.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").contentType("application/json")
						.content(corpo.getBytes(StandardCharsets.UTF_8)))
				.andReturn().getResponse().getStatus();
	}

	@Test
	void caf4_4_a_subida_cria_o_dono_da_admin_password_e_o_login_de_sempre_entra() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (var ctx = subir(banco.url(), SENHA)) {
			assertThat(ctx.isRunning()).isTrue();
			assertThat(login(ctx, "{\"senha\": \"" + SENHA + "\"}")).as("o formulário de hoje, só com a senha").isEqualTo(200);
			assertThat(login(ctx, "{\"senha\": \"errada\"}")).isEqualTo(401);
			assertThat(login(ctx, "{\"usuario\": \"dono\", \"senha\": \"" + SENHA + "\"}")).isEqualTo(200);
		}
		try (var c = banco.comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT login, papel, ativo, trocar_senha, senha_hash FROM equipe.membro")) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("dono");
			assertThat(rs.getString(2)).isEqualTo("dono");
			assertThat(rs.getBoolean(3)).isTrue();
			assertThat(rs.getBoolean(4)).isFalse();
			assertThat(SenhaScrypt.confere(SENHA, rs.getString(5))).isTrue();
			assertThat(rs.next()).isFalse();
		}
	}

	@Test
	void caf4_5_com_o_dono_ja_no_banco_a_subida_sem_a_admin_password_sobe_e_o_dono_continua_entrando(CapturedOutput saida) throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (var primeira = subir(banco.url(), SENHA)) {
			assertThat(primeira.isRunning()).isTrue();
		}
		// a janela da D8: depois de 7 dias a ADMIN_PASSWORD sai do .env e a aplicação sobe do mesmo jeito
		try (var segunda = subir(banco.url(), "")) {
			assertThat(segunda.isRunning()).isTrue();
			assertThat(login(segunda, "{\"senha\": \"" + SENHA + "\"}")).isEqualTo(200);
		}
		// e com ela ainda lá, só o aviso, sem redefinir a senha (mesmo com outra senha no ambiente)
		try (var terceira = subir(banco.url(), "outra-senha-sintetica-no-ambiente-01")) {
			assertThat(login(terceira, "{\"senha\": \"" + SENHA + "\"}")).as("a variável só cria o dono: a senha do banco manda").isEqualTo(200);
			assertThat(login(terceira, "{\"senha\": \"outra-senha-sintetica-no-ambiente-01\"}")).isEqualTo(401);
		}
		assertThat(saida.getAll()).contains("A ADMIN_PASSWORD não é mais usada").doesNotContain(SENHA).doesNotContain("outra-senha-sintetica-no-ambiente-01");
	}

	@Test
	void caf4_5_banco_novo_sem_a_admin_password_nao_sobe_e_a_mensagem_nao_leva_segredo() {
		var banco = PostgresDeTeste.migrado();
		assertThatThrownBy(() -> subir(banco.url(), "")).satisfies(erro -> {
			var texto = new StringBuilder();
			for (Throwable t = erro; t != null; t = t.getCause()) {
				texto.append(t.getMessage()).append('\n');
			}
			assertThat(texto.toString()).contains("ADMIN_PASSWORD").contains("Não há dono");
		});
	}
}
