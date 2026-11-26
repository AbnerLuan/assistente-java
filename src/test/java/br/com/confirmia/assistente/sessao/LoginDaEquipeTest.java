package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;

/**
 * O login do dono e dos membros pela camada da equipe (spec F4, F4a, D6, CAF4.6): o formulário só com a senha confere o hash do membro {@code dono} (criado da
 * ADMIN_PASSWORD), o contrato de hoje fica igual, e os dois caminhos de login dão o mesmo 401 com o mesmo custo de scrypt.
 */
class LoginDaEquipeTest extends BaseDaEquipe {

	@Test
	void caf4_6_so_com_a_senha_da_200_com_o_corpo_de_hoje_e_token_do_membro_com_versao() {
		var r = entrarComoDono(adminPassword);
		assertThat(status(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.size()).isEqualTo(2);
		var c = claims(corpo.get("token").asString());
		assertThat(c.get("sub").asString()).isEqualTo("e:" + DONO_ID);
		assertThat(c.get("v").asLong()).isEqualTo(1);
		assertThat(c.get("exp").asLong() - c.get("iat").asLong()).isEqualTo(12 * 3600);
		assertThat(status(obter("/api/eu", corpo.get("token").asString()))).isEqualTo(200);
		assertThat(naEquipeTexto("SELECT ultimo_login_em IS NOT NULL FROM equipe.membro WHERE id = 1")).isEqualTo("t");
	}

	@Test
	void caf4_6_senha_errada_da_401_senha_errada_e_conta_no_bloqueio_por_ip() {
		for (int i = 0; i < LIMITE; i++) {
			var r = entrarComoDono("errada-" + i, ip(7));
			assertThat(status(r)).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo("Senha errada");
		}
		var bloqueada = entrarComoDono(adminPassword, ip(7));
		assertThat(status(bloqueada)).isEqualTo(429);
		assertThat(detalhe(bloqueada)).isEqualTo(MSG_BLOQUEIO);
		// outro IP não é afetado
		assertThat(status(entrarComoDono(adminPassword, ip(8)))).isEqualTo(200);
	}

	@Test
	void caf4_6_com_usuario_igual_ao_login_do_dono_tambem_entra_e_a_caixa_do_login_nao_importa() {
		assertThat(status(entrar("dono", adminPassword))).isEqualTo(200);
		assertThat(status(entrar("  DONO ", adminPassword))).isEqualTo(200);
		var errada = entrar("dono", "errada");
		assertThat(status(errada)).isEqualTo(401);
		assertThat(detalhe(errada)).isEqualTo(ERRO_LOGIN);
	}

	@Test
	void caf4_6_membro_da_equipe_entra_com_usuario_e_senha() {
		long id = membroDaEquipe("bia.equipe");
		var r = entrar("bia.equipe", SENHA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(tokenDe(r)).get("sub").asString()).isEqualTo("e:" + id);
		// o formulário só com senha é do dono: a senha de um membro não entra por ali
		assertThat(status(entrarComoDono(SENHA))).isEqualTo(401);
	}

	@Test
	void caf4_6_membro_inativo_ou_login_inexistente_da_o_mesmo_401() {
		membroDaEquipe("bia.equipe");
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE login = 'bia.equipe'");
		var inativo = entrar("bia.equipe", SENHA);
		var inexistente = entrar("ninguem.aqui", SENHA);
		var errada = entrar("dono", "errada");
		for (var r : new org.springframework.test.web.servlet.MvcResult[]{inativo, inexistente, errada}) {
			assertThat(status(r)).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
		}
		assertThat(texto(inativo)).isEqualTo(texto(inexistente)).isEqualTo(texto(errada));
	}

	@Test
	void caf4_6_dono_inativo_nao_entra_nem_so_com_a_senha_nem_com_usuario() {
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE id = 1");
		var so = entrarComoDono(adminPassword);
		assertThat(status(so)).isEqualTo(401);
		assertThat(detalhe(so)).isEqualTo("Senha errada");
		assertThat(status(entrar("dono", adminPassword))).isEqualTo(401);
	}

	@Test
	void caf4_6_os_dois_caminhos_de_login_gastam_um_scrypt_so_em_qualquer_resultado() {
		membroDaEquipe("bia.equipe");
		naEquipe("INSERT INTO equipe.membro (login, nome, senha_hash, papel, ativo, criado_em, atualizado_em) VALUES ('fora.da.equipe', 'f', '" + HASH_PY
				+ "', 'equipe', false, now(), now())");
		usuarioDoPython("cli.usuario");
		try (var scrypt = Mockito.mockStatic(SenhaScrypt.class, Mockito.CALLS_REAL_METHODS)) {
			// cada tentativa de um IP: o bloqueio por IP (5 falhas) cortaria o scrypt das últimas
			entrar("bia.equipe", "errada", ip(21));
			entrar("bia.equipe", SENHA, ip(22));
			entrar("fora.da.equipe", SENHA, ip(23));
			entrar("ninguem.aqui", SENHA, ip(24));
			entrar("cli.usuario", "errada", ip(25));
			entrar("dono", adminPassword, ip(26));
			entrarComoDono("errada", ip(27));
			entrarComoDono(adminPassword, ip(28));
			scrypt.verify(() -> SenhaScrypt.confere(Mockito.anyString(), Mockito.anyString()), Mockito.times(8));
		}
	}

	@Test
	void caf4_6_sem_dono_nenhum_o_formulario_so_com_senha_da_401_e_nao_500() {
		naEquipe("DELETE FROM equipe.membro");
		var r = entrarComoDono(adminPassword);
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo("Senha errada");
	}

	@Test
	void caf4_6_a_senha_do_dono_so_vale_a_do_banco_e_nao_a_da_variavel_depois_que_ela_muda() {
		naEquipe("UPDATE equipe.membro SET senha_hash = '" + HASH_PY + "' WHERE id = 1");
		assertThat(status(entrarComoDono(adminPassword))).as("a ADMIN_PASSWORD só cria o dono: a senha do banco manda").isEqualTo(401);
		assertThat(status(entrarComoDono(SENHA))).isEqualTo(200);
	}

	@Test
	void caf4_6_login_de_um_usuario_do_painel_segue_igual() {
		usuarioDoPython("cli.usuario");
		var r = entrar("cli.usuario", SENHA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(tokenDe(r)).get("sub").asString()).startsWith("u:");
	}
}
