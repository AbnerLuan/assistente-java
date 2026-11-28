package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** CAP.1 (spec P, D3) na P4: com a chave desligada (o padrão), as quatro rotas da equipe da clínica dão 404 antes da permissão e nada é gravado. */
class EquipeDaClinicaDesligadaTest extends BaseDoPainelDoCliente {

	@Test
	void cap1_com_a_chave_desligada_as_rotas_da_equipe_dao_404_para_qualquer_usuario_e_nao_gravam() {
		String responsavel = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_equipe", "editar", "atendimento_exclusao", "editar"));
		String semNada = usuarioDoCliente(2, 295, "sem.perm", Map.of());
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("cliente_equipe", "editar"));
		for (String token : new String[]{responsavel, semNada, deA, tokenDoDonoDaEquipe()}) {
			assertThat(status(obterFora("/api/cliente/usuarios", token))).isEqualTo(404);
			var post = pedirFora("POST", "/api/cliente/usuarios", token,
					"{\"nome\":\"Rita\",\"email\":\"rita@clinica-b.example.com\",\"perfil\":\"recepcao\"}");
			assertThat(status(post)).isEqualTo(404);
			assertThat(texto(post)).isEqualTo("{\"detail\":\"Not Found\"}");
			assertThat(status(pedirFora("PUT", "/api/cliente/usuarios/" + USUARIO_DE_B, token, "{\"ativo\":false}"))).isEqualTo(404);
			assertThat(status(pedirFora("POST", "/api/cliente/usuarios/" + USUARIO_DE_B + "/senha", token, null))).isEqualTo(404);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2")).isEqualTo("2");
		assertThat(comoSuperusuario("SELECT ativo FROM painel_usuario WHERE id = " + USUARIO_DE_B)).isEqualTo("t");
	}

	@Test
	void cap1_com_a_chave_desligada_o_menu_nao_existe_e_o_painel_segue_operacao() {
		String responsavel = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_equipe", "editar", "atendimento_exclusao", "editar"));
		var r = painelComo(responsavel);
		assertThat(corpo(r).get("modo").asString()).isEqualTo("operacao");
		assertThat(corpo(r).get("menu").size()).isZero();
	}
}
