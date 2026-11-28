package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;

/**
 * A troca da própria senha do membro da equipe (spec F4, F4a, D7, CAF4.10): no lugar do 409 "troque no .env", grava o hash, sobe a versão e devolve sessão nova,
 * como para o usuário; senha atual errada é o 422 de hoje e conta no bloqueio; as regras de senha fraca são as de hoje.
 */
class TrocaDeSenhaDaEquipeTest extends BaseDaEquipe {

	private static final String URL = "/api/auth/senha";

	private MvcResult trocar(String token, String atual, String nova) {
		return json("POST", URL, token, mapa("senha_atual", atual, "senha_nova", nova));
	}

	@Test
	void caf4_10_o_dono_troca_a_senha_recebe_sessao_nova_e_a_antiga_cai() {
		String antigo = tokenDe(entrarComoDono(adminPassword));
		var r = trocar(antigo, adminPassword, SENHA_NOVA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(cabecalho(r, "Cache-Control")).isEqualTo("no-store");
		var novo = claims(tokenDe(r));
		assertThat(novo.get("sub").asString()).isEqualTo("e:" + DONO_ID);
		assertThat(novo.get("v").asLong()).isEqualTo(2);
		assertThat(corpo(r).has("expira_em")).isTrue();
		assertThat(versaoDoMembro(DONO_ID)).isEqualTo(2);
		assertThat(SenhaScrypt.confere(SENHA_NOVA, naEquipeTexto("SELECT senha_hash FROM equipe.membro WHERE id = 1"))).isTrue();
		assertThat(status(obter("/api/eu", antigo))).as("o token antigo deixa de valer").isEqualTo(401);
		assertThat(status(obter("/api/eu", tokenDe(r)))).isEqualTo(200);
		// a senha antiga (a ADMIN_PASSWORD) não entra mais e a nova sim, pelos dois caminhos
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(401);
		assertThat(status(entrarComoDono(SENHA_NOVA))).isEqualTo(200);
		assertThat(status(entrar("dono", SENHA_NOVA))).isEqualTo(200);
	}

	@Test
	void caf4_10_o_dono_pelo_token_com_iat_troca_a_senha_como_qualquer_membro_e_o_admin_de_antes_da_401() {
		assertThat(status(trocar(tokenAdminAntigo(), adminPassword, SENHA_NOVA))).isEqualTo(401);
		var r = trocar(tokenDoDonoComIat(), adminPassword, SENHA_NOVA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(tokenDe(r)).get("sub").asString()).isEqualTo("e:1");
	}

	@Test
	void caf4_10_o_membro_equipe_troca_a_dele_sem_mexer_na_do_dono() {
		long id = membroDaEquipe("bia.equipe");
		var r = trocar(tokenDaEquipe(id, 1), SENHA, SENHA_NOVA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(tokenDe(r)).get("sub").asString()).isEqualTo("e:" + id);
		assertThat(versaoDoMembro(id)).isEqualTo(2);
		assertThat(versaoDoMembro(DONO_ID)).isEqualTo(1);
		assertThat(status(entrar("bia.equipe", SENHA_NOVA))).isEqualTo(200);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void caf4_10_senha_atual_errada_da_422_conta_no_bloqueio_e_a_sessao_continua() {
		String token = tokenDoDonoDaEquipe();
		for (int i = 0; i < LIMITE; i++) {
			var r = trocar(token, "errada-" + i, SENHA_NOVA);
			assertThat(status(r)).isEqualTo(422);
			assertThat(detalhe(r)).isEqualTo("A senha atual não confere");
		}
		assertThat(status(trocar(token, adminPassword, SENHA_NOVA))).as("bloqueado pelo login do membro").isEqualTo(429);
		assertThat(status(obter("/api/eu", token))).isEqualTo(200);
		assertThat(versaoDoMembro(DONO_ID)).isEqualTo(1);
	}

	@Test
	void caf4_10_regras_de_senha_fraca_sao_as_de_hoje_e_a_senha_nunca_volta_na_resposta() {
		String token = tokenDoDonoDaEquipe();
		var curta = trocar(token, adminPassword, "curta");
		assertThat(status(curta)).isEqualTo(422);
		assertThat(detalhe(curta)).isEqualTo("A senha precisa ter de 10 a 128 caracteres");
		var igualAoLogin = trocar(token, adminPassword, "DONO");
		assertThat(status(igualAoLogin)).isEqualTo(422);
		var igual = trocar(token, adminPassword, adminPassword);
		assertThat(status(igual)).isEqualTo(422);
		assertThat(detalhe(igual)).isEqualTo("A senha nova precisa ser diferente da atual");
		for (var r : new MvcResult[]{curta, igualAoLogin, igual}) {
			assertThat(texto(r)).doesNotContain(adminPassword).doesNotContain(SENHA_NOVA);
		}
		assertThat(versaoDoMembro(DONO_ID)).isEqualTo(1);
	}

	@Test
	void caf4_10_redefinicao_no_meio_derruba_a_troca_antiga() {
		String token = tokenDoDonoDaEquipe();
		naEquipe("UPDATE equipe.membro SET versao_sessao = 2 WHERE id = 1");
		assertThat(status(trocar(token, adminPassword, SENHA_NOVA))).isEqualTo(401);
		assertThat(SenhaScrypt.confere(adminPassword, naEquipeTexto("SELECT senha_hash FROM equipe.membro WHERE id = 1"))).isTrue();
	}

	@Test
	void caf4_10_corpo_invalido_da_422_antes_de_qualquer_coisa() {
		assertThat(status(json("POST", URL, tokenDoDonoDaEquipe(), Map.of("senha_atual", adminPassword)))).isEqualTo(422);
		assertThat(status(json("POST", URL, null, mapa("senha_atual", "a", "senha_nova", "b")))).isEqualTo(401);
	}
}
