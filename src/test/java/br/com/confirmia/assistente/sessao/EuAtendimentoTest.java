package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA04.8 e CA04.9/CA04.11 no perfil ATENDIMENTO (outro contexto); portado de test_spec13_usuarios.py. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class EuAtendimentoTest extends BaseDeSessao {

	@Test
	void ca04_8_eu_do_dono_no_atendimento_tem_o_catalogo_do_atendimento() {
		// port: test_ca13_3_eu_do_master_no_atendimento_nao_tem_funcao_do_pessoal
		var eu = corpo(obter("/api/eu", tokenDoDonoComIat()));
		assertThat(eu.get("perfil").asString()).isEqualTo("ATENDIMENTO");
		assertThat(eu.get("funcoes")).isEqualTo(EuTest.catalogo().get("catalogo_do_perfil").get("ATENDIMENTO"));
		assertThat(eu.get("permissoes")).isEqualTo(EuTest.catalogo().get("do_master").get("ATENDIMENTO"));
		String funcoes = eu.get("funcoes").toString();
		assertThat(funcoes).doesNotContain("\"agentes\"").doesNotContain("\"custos\"").doesNotContain("\"servicos\"");
		assertThat(funcoes).contains("atendimento_config").contains("Conversas (técnico)");
	}

	@Test
	void ca04_8_eu_do_usuario_no_atendimento_so_mostra_funcao_do_atendimento() {
		// port: test_ca13_3_eu_do_usuario_nao_mostra_funcao_de_outro_perfil
		long id = criarUsuario("ana.teste", Map.of("agentes", "editar", "atendimento_fila", "ver", "custos", "ver"));
		var eu = corpo(obter("/api/eu", tokenDoUsuarioComIat(id, 1)));
		assertThat(eu.get("permissoes")).isEqualTo(JSON.readTree("{\"atendimento_fila\":\"ver\"}"));
		assertThat(eu.get("tipo").asString()).isEqualTo("usuario");
		assertThat(eu.get("perfil").asString()).isEqualTo("ATENDIMENTO");
		var u = corpo(obter("/api/usuarios/" + id, tokenDoDono()));
		assertThat(u.get("permissoes")).isEqualTo(JSON.readTree("{\"atendimento_fila\":\"ver\"}"));
	}

	@Test
	void ca04_9_no_atendimento_funcao_do_pessoal_da_422_no_put_e_no_post() {
		// port: test_ca13_3_no_atendimento_funcao_do_pessoal_da_422 (agentes, servicos, custos, admins_whatsapp)
		long id = criarUsuario("beltrano", Map.of());
		for (String funcao : new String[] { "agentes", "servicos", "custos", "admins_whatsapp" }) {
			assertThat(status(json("PUT", "/api/usuarios/" + id, tokenDoDono(),
					mapa("permissoes", mapa(funcao, "ver"))))).as(funcao).isEqualTo(422);
			assertThat(status(json("POST", "/api/usuarios", tokenDoDono(),
					mapa("login", "fulano", "nome", "F", "permissoes", mapa(funcao, "ver"))))).as(funcao).isEqualTo(422);
		}
	}

	@Test
	void ca04_9_atendimento_exclusao_so_tem_editar() {
		// port: test_atendimento_exclusao_so_tem_editar
		assertThat(status(json("POST", "/api/usuarios", tokenDoDono(),
				mapa("login", "fulano", "nome", "F", "permissoes", mapa("atendimento_exclusao", "ver"))))).isEqualTo(422);
		assertThat(status(json("POST", "/api/usuarios", tokenDoDono(), mapa("login", "beltrano", "nome", "B", "permissoes",
				mapa("atendimento_exclusao", "editar", "atendimento_fila", "ver"))))).isEqualTo(201);
	}

	@Test
	void ca04_11_no_atendimento_usuario_com_funcao_do_pessoal_gravada_a_mao_leva_403_nas_rotas_de_numeros_so_se_nao_tiver_a_funcao() {
		// port: test_ca13_3_no_atendimento_funcao_do_pessoal_nunca_vale_mesmo_gravada_no_banco: numeros vale nos dois perfis
		long id = criarUsuario("ana.teste", Map.of("agentes", "editar", "custos", "ver"));
		var r = obter("/api/numeros", tokenDoUsuarioComIat(id, 1));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("numeros");
	}
}
