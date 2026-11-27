package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CAP.1 (spec P, D3): com a chave desligada (o padrão), toda sessão é {@code operacao} e as outras rotas {@code /api/cliente/*} dão 404. */
class PainelDoClienteDesligadoTest extends BaseDoPainelDoCliente {

	@Test
	void cap1_com_a_chave_desligada_toda_sessao_e_operacao_inclusive_a_de_outro_cliente() {
		String tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		String tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		for (String token : new String[]{tokenDeB, tokenDeA, tokenDoDonoDaEquipe()}) {
			var r = painelComo(token);
			assertThat(status(r)).isEqualTo(200);
			assertThat(corpo(r).get("modo").asString()).isEqualTo("operacao");
			assertThat(corpo(r).get("cliente").isNull()).isTrue();
			assertThat(corpo(r).get("suporte").isNull()).isTrue();
		}
		var acesso = abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		assertThat(corpo(painelComo(tokenDaResposta(acesso))).get("modo").asString()).isEqualTo("operacao");
	}

	@Test
	void cap1_com_a_chave_desligada_o_inicio_da_404_como_rota_que_nao_existe() {
		String tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		var r = obterFora("/api/cliente/inicio", tokenDeB);
		assertThat(status(r)).isEqualTo(404);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"Not Found\"}");
	}

	@Test
	void cap1_com_a_chave_desligada_o_404_vem_antes_da_permissao() {
		assertThat(status(obterFora("/api/cliente/inicio", usuarioDoCliente(2, 295, "sem.perm", java.util.Map.of())))).isEqualTo(404);
	}

	@Test
	void cap1_sem_sessao_o_painel_da_401() {
		assertThat(status(obterFora("/api/cliente/painel", null))).isEqualTo(401);
	}

	@Test
	void d7_com_a_chave_desligada_o_csv_segue_como_hoje_para_o_usuario_de_qualquer_cliente() {
		String tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		assertThat(status(obterFora("/api/atendimento/indicadores.csv", tokenDeB))).isEqualTo(200);
	}

	@Test
	void cap11_cap14_com_a_chave_desligada_as_tres_rotas_da_p2_dao_404_antes_da_permissao_e_nao_gravam_nada() {
		String comTudo = usuarioDoCliente(2, USUARIO_DE_B, "bia.b",
				java.util.Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_exclusao", "editar"));
		String semNada = usuarioDoCliente(2, 295, "sem.perm", java.util.Map.of());
		numeroDoCliente(2, 201, "atend-c2-1", "conectado");
		for (String token : new String[]{comTudo, semNada}) {
			assertThat(status(obterFora("/api/cliente/atendimento/201", token))).isEqualTo(404);
			assertThat(status(pedirFora("PUT", "/api/cliente/atendimento/201", token, "{\"instrucoes\":\"x\"}"))).isEqualTo(404);
			assertThat(status(pedirFora("POST", "/api/cliente/primeiros-passos", token, "{\"acao\":\"dispensar\"}"))).isEqualTo(404);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM atendimento_config WHERE ia_instrucoes = 'x'")).isEqualTo("0");
	}
}
