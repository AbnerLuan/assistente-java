package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * A sessão do membro da equipe na API (spec F4, F4a, D6 e D7, CAF4.7 a CAF4.9): o {@code /api/eu} é byte a byte o do {@code master} de hoje, o membro passa onde o
 * {@code master} passa, a auditoria leva {@code equipe:<login>}, a versão derruba a sessão, o {@code admin} de antes da F4 vale até o {@code exp} como o dono e o
 * {@code acs} não vale.
 */
class SessaoDaEquipeTest extends BaseDaEquipe {

	/** O corpo do {@code /api/eu} do master de hoje, na ordem dos campos (EuTest e o catálogo do Python). */
	private String euDoMaster() {
		var eu = corpo(obter("/api/eu", tokenDoDonoComIat()));
		return eu.toString();
	}

	@Test
	void caf4_7_eu_do_membro_e_byte_a_byte_o_do_master() {
		var doMembro = obter("/api/eu", tokenDoDonoDaEquipe());
		assertThat(status(doMembro)).isEqualTo(200);
		assertThat(texto(doMembro)).isEqualTo(texto(obter("/api/eu", tokenDoDonoComIat())));
		var eu = corpo(doMembro);
		assertThat(eu.get("tipo").asString()).isEqualTo("master");
		assertThat(eu.get("id").isNull()).isTrue();
		assertThat(eu.get("login").isNull()).isTrue();
		assertThat(eu.get("nome").asString()).isEqualTo("Administrador");
		assertThat(eu.get("trocar_senha").asBoolean()).isFalse();
		assertThat(eu.size()).isEqualTo(8);
		assertThat(eu.toString()).isEqualTo(euDoMaster());
		assertThat(cabecalhos(doMembro)).isEqualTo(cabecalhos(obter("/api/eu", tokenDoDonoComIat())));
	}

	@Test
	void caf4_7_membro_equipe_tem_o_mesmo_eu_e_passa_nas_rotas_do_master() {
		long id = membroDaEquipe("bia.equipe");
		String token = tokenDaEquipe(id, 1);
		assertThat(texto(obter("/api/eu", token))).isEqualTo(texto(obter("/api/eu", tokenDoDonoComIat())));
		for (String rota : List.of("/api/usuarios", "/api/auditoria?limite=5", "/api/logs", "/api/status", "/api/conversas")) {
			assertThat(status(obter(rota, token))).as(rota).isEqualTo(status(obter(rota, tokenDoDonoComIat())));
			assertThat(status(obter(rota, token))).as(rota).isEqualTo(200);
		}
	}

	@Test
	void caf4_7_escrita_do_membro_grava_equipe_login_com_usuario_nulo_e_aparece_no_filtro_do_administrador() {
		var r = json("POST", "/api/usuarios", tokenDoDonoDaEquipe(), mapa("login", "novo.usuario", "nome", "Novo", "permissoes", Map.of()));
		assertThat(status(r)).isEqualTo(201);
		var linhas = auditoriaTodas();
		assertThat(linhas).hasSize(1);
		assertThat(linhas.get(0).get("usuario_id")).isNull();
		assertThat(linhas.get(0).get("login")).isEqualTo("equipe:dono");
		assertThat(linhas.get(0).get("rota")).isEqualTo("/api/usuarios");
		// o filtro "Administrador" da tela (usuario_id nulo) acha a linha da equipe
		assertThat(contar("SELECT count(*) FROM painel_auditoria WHERE usuario_id IS NULL")).isEqualTo(1);
		var lista = obter("/api/auditoria?limite=10", tokenDoDonoDaEquipe());
		assertThat(corpo(lista).toString()).contains("equipe:dono");
	}

	@Test
	void caf4_7_o_membro_equipe_grava_com_o_login_dele() {
		long id = membroDaEquipe("bia.equipe");
		json("POST", "/api/usuarios", tokenDaEquipe(id, 1), mapa("login", "novo.usuario", "nome", "Novo", "permissoes", Map.of()));
		assertThat(auditoriaTodas().get(0).get("login")).isEqualTo("equipe:bia.equipe");
	}

	@Test
	void caf4_8_versao_trocada_ou_membro_desativado_da_401() {
		long id = membroDaEquipe("bia.equipe");
		String token = tokenDaEquipe(id, 1);
		assertThat(status(obter("/api/eu", token))).isEqualTo(200);
		naEquipe("UPDATE equipe.membro SET versao_sessao = versao_sessao + 1 WHERE id = " + id);
		var r = obter("/api/eu", token);
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo(detalhe(obter("/api/eu", tokenDoUsuarioComIat(999, 1))));
		assertThat(status(obter("/api/eu", tokenDaEquipe(id, 2)))).isEqualTo(200);
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE id = " + id);
		assertThat(status(obter("/api/eu", tokenDaEquipe(id, 2)))).isEqualTo(401);
	}

	@Test
	void caf4_8_o_dono_inativo_derruba_o_token_do_membro() {
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE id = 1");
		assertThat(status(obter("/api/eu", tokenDoDonoDaEquipe()))).isEqualTo(401);
		assertThat(status(obter("/api/eu", tokenDoDonoComIat()))).isEqualTo(401);
	}

	@Test
	void cax2_o_token_admin_de_antes_da_f4_da_401_mesmo_vigente_e_o_do_membro_dono_escreve_como_equipe_dono() {
		String admin = tokenAdminAntigo();
		assertThat(claims(admin).get("sub").asString()).isEqualTo("admin");
		assertThat(status(obter("/api/eu", admin))).isEqualTo(401);
		assertThat(status(json("POST", "/api/usuarios", admin, mapa("login", "novo.usuario", "nome", "Novo", "permissoes", Map.of())))).isEqualTo(401);
		assertThat(auditoriaTodas()).as("o 401 nao audita escrita").isEmpty();
		// o dono como membro e:1 segue valendo e escreve com a auditoria equipe:dono
		String dono = tokenDoDonoComIat();
		assertThat(status(obter("/api/eu", dono))).isEqualTo(200);
		json("POST", "/api/usuarios", dono, mapa("login", "novo.usuario", "nome", "Novo", "permissoes", Map.of()));
		assertThat(auditoriaTodas().get(0).get("login")).isEqualTo("equipe:dono");
		// vencido: 401 como sempre
		var vencido = padrao("e:1", 1L);
		vencido.put("exp", agoraEpoch() - 1);
		assertThat(status(obter("/api/eu", assinarMapa(vencido)))).isEqualTo(401);
	}

	@Test
	void caf4_9_o_renovar_do_dono_devolve_e_id_com_a_versao_do_banco_e_nenhum_caminho_emite_admin() {
		var renovado = semCorpo("POST", "/api/auth/renovar", tokenDoDonoComIat());
		assertThat(status(renovado)).isEqualTo(200);
		var c = claims(tokenDe(renovado));
		assertThat(c.get("sub").asString()).isEqualTo("e:" + DONO_ID);
		assertThat(c.get("v").asLong()).isEqualTo(1);
		// o renovar do e:<id> segue e:<id>; o login também
		assertThat(claims(tokenDe(semCorpo("POST", "/api/auth/renovar", tokenDoDonoDaEquipe()))).get("sub").asString()).isEqualTo("e:1");
		assertThat(claims(tokenDe(entrarComoDono(adminPassword))).get("sub").asString()).isEqualTo("e:1");
	}

	@Test
	void caf4_9_token_de_membro_com_a_claim_acs_da_401_na_f4a() {
		var claims = padrao("e:" + DONO_ID, 1L);
		claims.put("acs", 7);
		assertThat(status(obter("/api/eu", assinarMapa(claims)))).isEqualTo(401);
		var admin = padrao("admin", null);
		admin.put("acs", 7);
		assertThat(status(obter("/api/eu", assinarMapa(admin)))).isEqualTo(401);
		// o renovar com ele também
		assertThat(status(semCorpo("POST", "/api/auth/renovar", assinarMapa(claims)))).isEqualTo(401);
	}

	@Test
	void caf4_9_acs_num_token_de_usuario_e_ignorado_e_o_pedido_segue_como_usuario() {
		long id = usuarioDoPython("cli.usuario", Map.of("custos", "ver"));
		var claims = padrao("u:" + id, 1L);
		claims.put("acs", 7);
		var r = obter("/api/eu", assinarMapa(claims));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("tipo").asString()).isEqualTo("usuario");
	}

	@ParameterizedTest
	@ValueSource(strings = {"e:0", "e:-1", "e:abc", "e:", "e:01", "e:1.5", "e:99999999999999999999", "e: 1", "E:1", "e:1 ", "e:99"})
	void sub_da_equipe_invalido_ou_inexistente_da_401(String sub) {
		var claims = padrao(sub, 1L);
		assertThat(status(obter("/api/eu", assinarMapa(claims)))).as(sub).isEqualTo(401);
	}

	@Test
	void e_um_sem_v_ou_com_v_que_nao_e_inteiro_da_401() {
		assertThat(status(obter("/api/eu", assinarMapa(padrao("e:1", null))))).isEqualTo(401);
		for (Object v : new Object[]{"1", 1.5, true, List.of(1), Map.of("a", 1)}) {
			var claims = new LinkedHashMap<>(padrao("e:1", null));
			claims.put("v", v);
			assertThat(status(obter("/api/eu", assinarMapa(claims)))).as(String.valueOf(v)).isEqualTo(401);
		}
		assertThat(status(obter("/api/eu", assinarMapa(padrao("e:1", 2L))))).as("v de outra versão").isEqualTo(401);
	}

	@Test
	void usuario_de_cliente_nao_vira_membro_e_membro_nao_vira_usuario_pelo_mesmo_id() {
		long id = usuarioDoPython("cli.usuario", Map.of());
		// u:<id> e e:<id> são mundos diferentes: o id do usuário no token da equipe não acha membro
		assertThat(status(obter("/api/eu", tokenDaEquipe(id + 100, 1)))).isEqualTo(401);
		assertThat(status(obter("/api/usuarios", tokenDoUsuarioComIat(id, 1)))).as("usuário do painel segue 403 nas rotas do dono").isEqualTo(403);
	}

	@Test
	void o_hash_do_membro_nunca_aparece_em_resposta() {
		JsonNode eu = corpo(obter("/api/eu", tokenDoDonoDaEquipe()));
		assertThat(eu.toString()).doesNotContain("scrypt").doesNotContain("senha_hash");
	}
}
