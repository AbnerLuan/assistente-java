package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * O passe entre painéis com a camada da equipe (spec F4, F4a, D7, CAF4.11): só o membro {@code dono} emite; o passe tem o formato de hoje ({@code sub: "admin"}); o
 * outro lado, ao trocar, emite a sessão do <b>seu</b> {@code dono} ({@code e:<id>}, com a versão); membro {@code equipe} recebe {@code 403 "master"}.
 */
class PasseDaEquipeTest extends PasseBase {

	private long membroDaEquipe(String login) {
		BaseDaEquipeAjuda.naEquipe(
				"INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) VALUES ('" + login + "', '" + login + "', '"
						+ HASH_PY + "', 'equipe', false, now(), now())");
		return Long.parseLong(BaseDaEquipeAjuda.naEquipeTexto("SELECT id FROM equipe.membro WHERE login = '" + login + "'"));
	}

	@Test
	void caf4_11_o_dono_emite_o_passe_com_o_formato_de_hoje() {
		var r = semCorpo("POST", URL_PASSE, assinarMapa(padrao("e:1", 1L)));
		assertThat(status(r)).isEqualTo(200);
		String url = corpo(r).get("url").asString();
		String passe = registrar(url.substring(url.indexOf("#passe=") + "#passe=".length()));
		var claims = claimsDoPasse(passe);
		assertThat(claims.get("sub").asString()).isEqualTo("admin");
		assertThat(claims.get("iss").asString()).isEqualTo(perfil());
		assertThat(claims.get("aud").asString()).isEqualTo(outroPerfil());
	}

	@Test
	void caf4_11_o_admin_de_antes_da_f4_tambem_emite() {
		assertThat(status(semCorpo("POST", URL_PASSE, tokenDoDonoComIat()))).isEqualTo(200);
	}

	@Test
	void caf4_11_membro_equipe_recebe_403_master() {
		long id = membroDaEquipe("bia.equipe");
		var r = semCorpo("POST", URL_PASSE, assinarMapa(padrao("e:" + id, 1L)));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("master");
	}

	@Test
	void caf4_11_o_outro_lado_ao_trocar_emite_a_sessao_do_seu_dono_com_a_versao() {
		BaseDaEquipeAjuda.naEquipe("UPDATE equipe.membro SET versao_sessao = 4 WHERE id = 1");
		var r = trocar(passe());
		assertThat(status(r)).isEqualTo(200);
		var claims = claims(tokenDe(r));
		assertThat(claims.get("sub").asString()).isEqualTo("e:1");
		assertThat(claims.get("v").asLong()).isEqualTo(4);
		assertThat(status(obter("/api/eu", tokenDe(r)))).isEqualTo(200);
	}

	@Test
	void caf4_11_sem_dono_ativo_aqui_o_passe_aceito_nao_vira_sessao() {
		BaseDaEquipeAjuda.naEquipe("UPDATE equipe.membro SET ativo = false WHERE id = 1");
		var r = trocar(passe());
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo(PASSE_INVALIDO);
	}
}
