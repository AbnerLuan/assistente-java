package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.sessao.infra.RepositorioDeUsuarios;

/**
 * Login único entre as camadas pela rota de usuários (spec F4, F4a, D4, CAF4.12): criar ou renomear um usuário do painel com o login de um membro da equipe é o
 * {@code 409} de hoje, inclusive na corrida em que o membro nasce entre a conferência e o {@code INSERT} (o 23505 do gatilho da V10 vira o mesmo 409).
 */
class LoginUnicoNaRotaDeUsuariosTest extends BaseDaEquipe {

	private static final String CONFLITO = "Já existe um usuário com esse login";

	@MockitoSpyBean
	RepositorioDeUsuarios usuarios;

	private org.springframework.test.web.servlet.MvcResult criar(String login) {
		return json("POST", "/api/usuarios", tokenDoDonoDaEquipe(), mapa("login", login, "nome", "Nome " + login, "permissoes", Map.of()));
	}

	@Test
	void caf4_12_criar_com_o_login_de_um_membro_da_409_e_nao_grava_nada() {
		membroDaEquipe("bia.equipe");
		for (String login : new String[]{"bia.equipe", "BIA.EQUIPE", " dono "}) {
			var r = criar(login);
			assertThat(status(r)).as(login).isEqualTo(409);
			assertThat(detalhe(r)).isEqualTo(CONFLITO);
		}
		assertThat(contar("SELECT count(*) FROM painel_usuario")).isZero();
	}

	@Test
	void caf4_12_na_corrida_o_gatilho_vira_o_mesmo_409() {
		membroDaEquipe("bia.equipe");
		// a conferência (que já pergunta à camada) não viu o membro: só o gatilho do banco o pega
		doReturn(false).when(usuarios).loginExiste(any(), any());
		var r = criar("bia.equipe");
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo(CONFLITO);
		assertThat(contar("SELECT count(*) FROM painel_usuario")).isZero();
	}

	@Test
	void caf4_12_renomear_para_o_login_de_um_membro_da_409_com_e_sem_a_conferencia() {
		membroDaEquipe("bia.equipe");
		long id = usuarioDoPython("cli.usuario");
		var renomear = json("PUT", "/api/usuarios/" + id, tokenDoDonoDaEquipe(), mapa("login", "bia.equipe"));
		assertThat(status(renomear)).isEqualTo(409);
		assertThat(detalhe(renomear)).isEqualTo(CONFLITO);
		doReturn(false).when(usuarios).loginExiste(any(), any());
		var corrida = json("PUT", "/api/usuarios/" + id, tokenDoDonoDaEquipe(), mapa("login", "bia.equipe"));
		assertThat(status(corrida)).isEqualTo(409);
		assertThat(detalhe(corrida)).isEqualTo(CONFLITO);
		assertThat(linhaDoUsuario(id).get("login")).isEqualTo("cli.usuario");
	}

	@Test
	void caf4_12_login_de_um_usuario_de_outro_cliente_continua_livre_para_a_conferencia_normal_e_o_membro_nao_o_ve() {
		var r = criar("novo.usuario");
		assertThat(status(r)).isEqualTo(201);
		var repetido = criar("novo.usuario");
		assertThat(status(repetido)).isEqualTo(409);
	}
}
