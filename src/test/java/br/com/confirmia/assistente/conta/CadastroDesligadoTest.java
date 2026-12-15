package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/**
 * Spec C, C2, D16, CAC.7: com a chave {@code cadastro-aberto} desligada (o padrão) toda rota pública do cadastro responde {@code 404}, até com corpo inválido, e
 * {@code GET /api/conta/config} diz que o cadastro está fechado (nunca {@code 404}); o login e o resto do painel seguem como antes.
 */
class CadastroDesligadoTest extends BaseDaConta {

	@Test
	void cac7_as_rotas_publicas_do_cadastro_dao_404_com_a_chave_desligada() {
		for (String rota : List.of("/api/conta/cadastro", "/api/conta/verificar", "/api/conta/verificar/reenviar", "/api/conta/senha/esqueci",
				"/api/conta/senha/redefinir")) {
			var valido = enviar("POST", rota, null, json("email", "a@b.com", "token", "x", "senha", "y"));
			assertThat(status(valido)).as(rota).isEqualTo(404);
			assertThat(detalhe(valido)).isEqualTo("Not Found");
			// o corpo nem é lido: lixo e JSON quebrado também dão 404
			assertThat(status(enviar("POST", rota, null, "{quebrado"))).as(rota).isEqualTo(404);
		}
	}

	@Test
	void cac7_a_config_diz_cadastro_fechado_e_o_login_segue_igual() {
		var r = obter("/api/conta/config", null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactly("cadastro_aberto", "google", "email", "empresa");
		assertThat(corpo(r).get("cadastro_aberto").asBoolean()).isFalse();
		assertThat(corpo(r).get("google").asBoolean()).isFalse();
		assertThat(corpo(r).get("email").asBoolean()).isFalse();
		// o login de hoje: usuário que não existe dá o 401 de sempre, e as rotas de hoje seguem pedindo token
		var login = enviar("POST", "/api/auth/login", null, json("usuario", "ninguem@exemplo.com", "senha", "qualquer-senha-123"));
		assertThat(status(login)).isEqualTo(401);
		assertThat(status(obter("/api/numeros", null))).isEqualTo(401);
	}

	@Test
	void cac7_a_situacao_pede_sessao() {
		assertThat(status(obter("/api/conta/situacao", null))).isEqualTo(401);
	}
}
