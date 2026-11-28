package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Spec J, D4: a sessão do dono que o passe entre painéis emite (POST /api/auth/passe/trocar) também é um acesso e fica no registro da equipe. */
class RegistroDeAcessoPeloPasseTest extends PasseBase {

	@Test
	void o_passe_aceito_grava_o_acesso_do_dono_com_o_ip() {
		var r = trocar(passe(), "198.51.100.60");
		assertThat(status(r)).isEqualTo(200);

		assertThat(BaseDaEquipeAjuda.naEquipeTexto("SELECT membro_id || '/' || ip FROM equipe.registro_de_acesso_do_membro")).isEqualTo("1/198.51.100.60");
	}

	@Test
	void o_passe_recusado_nao_grava() {
		var r = trocar("lixo", "198.51.100.61");
		assertThat(status(r)).isEqualTo(401);

		assertThat(BaseDaEquipeAjuda.naEquipeTexto("SELECT count(*) FROM equipe.registro_de_acesso_do_membro")).isEqualTo("0");
	}
}
