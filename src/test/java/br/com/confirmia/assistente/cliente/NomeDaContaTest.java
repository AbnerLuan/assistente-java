package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAP2.1 e CAP2.2 (spec P1), com PostgreSQL e dois clientes: o usuário logado troca só o próprio nome ({@code PUT /api/conta/nome}); aparado, de 1 a 100 caracteres; o login não muda; em "ver
 * como" (qualquer modo) a rota recusa; um usuário nunca altera o nome de outro nem de outro cliente.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class NomeDaContaTest extends BaseDoPainelDoCliente {

	private String tokenDeAna;
	private String tokenDeBia;
	private String tokenDeCida;

	@BeforeEach
	void cenario() {
		criarCliente(3, "Clinica Sintetica C", "ativo");
		tokenDeAna = usuarioDoCliente(2, 290, "ana.b", Map.of("atendimento_indicadores", "ver"));
		tokenDeBia = usuarioDoCliente(2, 291, "bia.b", Map.of("atendimento_indicadores", "ver"));
		tokenDeCida = usuarioDoCliente(3, 390, "cida.c", Map.of("atendimento_indicadores", "ver"));
	}

	private String nomeDe(long usuario, long cliente) {
		return comoSuperusuario("SELECT nome FROM painel_usuario WHERE id = " + usuario + " AND tenant_id = " + cliente);
	}

	@Test
	void cap2_1_o_usuario_troca_o_proprio_nome_aparado_e_o_eu_devolve_o_novo_sem_mudar_o_login() {
		var r = pedirFora("PUT", "/api/conta/nome", tokenDeAna, "{\"nome\":\"  Ana Paula Souza  \"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("Ana Paula Souza");
		assertThat(nomeDe(290, 2)).isEqualTo("Ana Paula Souza");
		var eu = corpo(obterFora("/api/eu", tokenDeAna));
		assertThat(eu.get("nome").asString()).isEqualTo("Ana Paula Souza");
		assertThat(eu.get("login").asString()).isEqualTo("ana.b");
	}

	@Test
	void cap2_1_vazio_so_espacos_e_mais_de_100_caracteres_dao_422_e_o_nome_fica() {
		for (String corpo : new String[]{"{\"nome\":\"\"}", "{\"nome\":\"   \"}", "{\"nome\":\"" + "a".repeat(101) + "\"}", "{}", "{\"nome\":5}",
				"{\"nome\":\"Ana\",\"login\":\"outro\"}"}) {
			var r = pedirFora("PUT", "/api/conta/nome", tokenDeAna, corpo);
			assertThat(status(r)).as(corpo.length() > 60 ? "longo" : corpo).isEqualTo(422);
		}
		assertThat(nomeDe(290, 2)).isEqualTo("ana.b");
		assertThat(status(pedirFora("PUT", "/api/conta/nome", tokenDeAna, "{\"nome\":\"" + "a".repeat(100) + "\"}"))).as("100 é o limite").isEqualTo(200);
	}

	@Test
	void cap2_2_em_ver_como_qualquer_modo_a_rota_recusa_e_nada_muda() {
		for (String modo : new String[]{"ver", "editar"}) {
			String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, modo, "editar".equals(modo) ? "a pedido do cliente" : null));
			var r = pedirFora("PUT", "/api/conta/nome", acesso, "{\"nome\":\"Equipe\"}");
			assertThat(status(r)).as(modo + " " + texto(r)).isEqualTo(403);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"somente_leitura\"}");
		}
		assertThat(nomeDe(290, 2)).isEqualTo("ana.b");
		assertThat(nomeDe(291, 2)).isEqualTo("bia.b");
	}

	@Test
	void cap2_2_em_ver_como_o_403_vem_antes_de_validar_o_corpo() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		var r = pedirFora("PUT", "/api/conta/nome", acesso, "{\"nome\":\"\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"somente_leitura\"}");
	}

	@Test
	void cap2_1_o_limite_conta_pontos_de_codigo_e_nao_unidades_utf16() {
		String cem = "😀".repeat(100);
		assertThat(status(pedirFora("PUT", "/api/conta/nome", tokenDeAna, "{\"nome\":\"" + cem + "\"}"))).isEqualTo(200);
		assertThat(status(pedirFora("PUT", "/api/conta/nome", tokenDeAna, "{\"nome\":\"" + cem + "😀\"}"))).isEqualTo(422);
	}

	@Test
	void cap2_2_cada_usuario_troca_so_o_proprio_nome_e_a_equipe_fora_de_acesso_nao_tem_nome_de_cliente() {
		assertThat(status(pedirFora("PUT", "/api/conta/nome", tokenDeBia, "{\"nome\":\"Bia Lima\"}"))).isEqualTo(200);
		assertThat(status(pedirFora("PUT", "/api/conta/nome", tokenDeCida, "{\"nome\":\"Cida Reis\"}"))).isEqualTo(200);
		assertThat(nomeDe(291, 2)).isEqualTo("Bia Lima");
		assertThat(nomeDe(290, 2)).as("o outro usuário do mesmo cliente não muda").isEqualTo("ana.b");
		assertThat(nomeDe(390, 3)).isEqualTo("Cida Reis");
		var daEquipe = pedirFora("PUT", "/api/conta/nome", tokenDoDonoDaEquipe(), "{\"nome\":\"Dono\"}");
		assertThat(status(daEquipe)).isIn(403, 404);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE nome = 'Dono'")).isEqualTo("0");
	}
}
