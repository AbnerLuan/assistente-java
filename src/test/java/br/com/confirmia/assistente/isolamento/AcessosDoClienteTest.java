package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import tools.jackson.databind.JsonNode;

/**
 * Spec O, O5 (CAO5.1, CAO5.2, CAO.T): as funções extras liberadas por cliente. B e C são clientes que não são o da instalação, cada um com um usuário (o responsável, com todas as
 * funções gravadas: a barreira da spec P é que decide). Cliente novo nasce com tudo desligado; ligar Envio em massa para B faz o item aparecer no painel dele e as rotas aceitarem o
 * usuário de B (e só o de B); desligar faz sumir e recusar (403) de novo, mesmo com a URL. As duas ações exigem motivo e ficam no histórico com quem e quando. O usuário do cliente
 * não liga a própria função, e a equipe opera o envio em massa pela sessão de acesso mesmo com a função desligada.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta"})
class AcessosDoClienteTest extends TesteDaEquipe {

	private static final long USUARIO_DE_B = 290;
	private static final long USUARIO_DE_C = 390;
	private static final long B = 2;
	private static final long C = 3;
	private static final String ROTA_DO_ENVIO = "/api/atendimento/envios";

	private String tokenDeB;
	private String tokenDeC;

	@BeforeEach
	void semear() {
		criarCliente(B, "Cliente B", "ativo");
		criarCliente(C, "Cliente C", "ativo");
		usuario(B, USUARIO_DE_B, "bia.b");
		usuario(C, USUARIO_DE_C, "caio.c");
		tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		tokenDeC = tokenDoUsuario(USUARIO_DE_C);
	}

	private static void usuario(long cliente, long id, String login) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '"
					+ CatalogoDePermissoes.nivelMaximo(funcao) + "')");
		}
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
	}

	private String ligar(long cliente, boolean ligada, String motivo) {
		var r = pedirFora("PUT", "/api/equipe/clientes/" + cliente + "/acessos/envio_em_massa", tokenDoDonoDaEquipe(),
				"{\"ligada\":" + ligada + ",\"motivo\":\"" + motivo + "\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return texto(r);
	}

	private JsonNode menuDe(String token) {
		var r = obterFora("/api/cliente/painel", token);
		assertThat(status(r)).isEqualTo(200);
		return corpo(r).get("menu");
	}

	private static boolean contem(JsonNode menu, String item) {
		for (JsonNode n : menu) {
			if (item.equals(n.asString())) {
				return true;
			}
		}
		return false;
	}

	private JsonNode funcao(long cliente, String chave) {
		var r = obterFora("/api/equipe/clientes/" + cliente + "/acessos", tokenDoDonoDaEquipe());
		assertThat(status(r)).isEqualTo(200);
		for (JsonNode f : corpo(r).get("funcoes")) {
			if (chave.equals(f.get("funcao").asString())) {
				return f;
			}
		}
		throw new AssertionError("função fora da lista: " + chave);
	}

	@Test
	void cao5_1_cliente_novo_nasce_com_todas_as_funcoes_extras_desligadas() {
		var r = obterFora("/api/equipe/clientes/" + B + "/acessos", tokenDoDonoDaEquipe());
		assertThat(status(r)).isEqualTo(200);
		var funcoes = corpo(r).get("funcoes");
		assertThat(funcoes.size()).isGreaterThanOrEqualTo(2);
		for (JsonNode f : funcoes) {
			if ("liga".equals(f.get("tipo").asString())) {
				assertThat(f.get("ligada").asBoolean()).as(f.get("funcao").asString()).isFalse();
			}
			assertThat(f.get("motivo").isNull()).isTrue();
		}
		assertThat(funcao(B, "numeros_whatsapp").get("limite").asInt()).isEqualTo(1);
		assertThat(corpo(r).get("historico").size()).isZero();
		// e o usuário do cliente não alcança o envio em massa, mesmo com a função gravada, nem o vê no menu
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeB))).isEqualTo(403);
		assertThat(contem(menuDe(tokenDeB), "envio-em-massa")).isFalse();
	}

	@Test
	void cao5_2_ligar_faz_o_menu_mostrar_e_a_rota_aceitar_so_o_usuario_daquele_cliente() {
		ligar(B, true, "Combinado com o cliente na reunião");
		assertThat(contem(menuDe(tokenDeB), "envio-em-massa")).isTrue();
		var rota = obterFora(ROTA_DO_ENVIO, tokenDeB);
		assertThat(status(rota)).isEqualTo(200);
		assertThat(texto(rota)).isEqualTo("[]");
		// o outro cliente segue sem a função
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeC))).isEqualTo(403);
		assertThat(contem(menuDe(tokenDeC), "envio-em-massa")).isFalse();
		assertThat(funcao(C, "envio_em_massa").get("ligada").asBoolean()).isFalse();
	}

	@Test
	void cao5_2_desligar_faz_o_item_sumir_e_a_rota_recusar_com_403_mesmo_pela_url() {
		ligar(B, true, "Liberado para o teste de envio");
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeB))).isEqualTo(200);
		ligar(B, false, "Cliente pediu para suspender");
		var recusada = obterFora(ROTA_DO_ENVIO, tokenDeB);
		assertThat(status(recusada)).isEqualTo(403);
		assertThat(texto(recusada)).contains("atendimento_envio_massa");
		assertThat(status(pedirFora("POST", ROTA_DO_ENVIO + "/previa", tokenDeB, "{}"))).isEqualTo(403);
		assertThat(contem(menuDe(tokenDeB), "envio-em-massa")).isFalse();
	}

	@Test
	void cao5_2_a_funcao_liberada_vale_para_quem_a_grade_traz_e_para_o_responsavel_e_nao_para_o_resto() {
		// um usuário sem a função gravada e sem ser o responsável nunca a recebe, mesmo com o cliente liberado
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (291, 'bruno.b', 'bruno.b', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (291, 'atendimento_conversas', 'ver')");
		String tokenDeBruno = tokenDoUsuario(291);
		ligar(B, true, "Liberado para o teste de envio");
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeBruno))).isEqualTo(403);
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeB))).isEqualTo(200);
	}

	@Test
	void cao5_2_as_duas_acoes_exigem_motivo_e_ficam_registradas_com_quem_e_quando() {
		var url = "/api/equipe/clientes/" + B + "/acessos/envio_em_massa";
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"ligada\":true}"))).as("sem motivo").isEqualTo(422);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"ab\"}"))).as("motivo curto").isEqualTo(422);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"   \"}"))).as("só espaços").isEqualTo(422);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"" + "x".repeat(501) + "\"}"))).as("motivo longo")
				.isEqualTo(422);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.funcao_do_cliente")).as("nada gravado sem motivo válido").isEqualTo("0");
		ligar(B, true, "  Liberado a pedido do cliente  ");
		ligar(B, false, "Suspenso por inadimplência");
		var historico = corpo(obterFora("/api/equipe/clientes/" + B + "/acessos", tokenDoDonoDaEquipe())).get("historico");
		assertThat(historico.size()).isEqualTo(2);
		assertThat(historico.get(0).get("ligada").asBoolean()).isFalse();
		assertThat(historico.get(0).get("motivo").asString()).isEqualTo("Suspenso por inadimplência");
		assertThat(historico.get(0).get("por").asString()).isEqualTo("Administrador");
		assertThat(historico.get(0).get("em").asString()).isNotBlank();
		assertThat(historico.get(1).get("motivo").asString()).isEqualTo("Liberado a pedido do cliente");
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.funcao_do_cliente WHERE cliente_id = " + B)).isEqualTo("2");
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.funcao_do_cliente WHERE cliente_id = " + C)).isEqualTo("0");
		// repetir o estado de hoje não grava linha nova
		var repetida = pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"ligada\":false,\"motivo\":\"De novo, sem mudar nada\"}");
		assertThat(status(repetida)).isEqualTo(409);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.funcao_do_cliente WHERE cliente_id = " + B)).isEqualTo("2");
	}

	@Test
	void cao_t_o_usuario_do_cliente_nao_liga_a_propria_funcao_nem_a_de_outro_nem_a_sessao_de_acesso() {
		var url = "/api/equipe/clientes/" + B + "/acessos/envio_em_massa";
		var corpo = "{\"ligada\":true,\"motivo\":\"Eu mesmo liguei\"}";
		assertThat(status(pedirFora("PUT", url, tokenDeB, corpo))).isEqualTo(403);
		assertThat(status(pedirFora("PUT", "/api/equipe/clientes/" + C + "/acessos/envio_em_massa", tokenDeB, corpo))).isEqualTo(403);
		assertThat(status(obterFora("/api/equipe/clientes/" + B + "/acessos", tokenDeB))).isEqualTo(403);
		// nem a equipe com acesso ao cliente: a rota é da equipe na instalação dela
		String tokenDeAcesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "editar", "Teste de acessos do cliente"));
		assertThat(status(pedirFora("PUT", url, tokenDeAcesso, corpo))).isEqualTo(403);
		assertThat(status(obterFora("/api/equipe/clientes/" + B + "/acessos", tokenDeAcesso))).isEqualTo(403);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.funcao_do_cliente")).isEqualTo("0");
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeB))).isEqualTo(403);
	}

	@Test
	void cao5_a_equipe_opera_o_envio_em_massa_na_sessao_de_acesso_mesmo_com_a_funcao_desligada() {
		assertThat(funcao(B, "envio_em_massa").get("ligada").asBoolean()).isFalse();
		String tokenDeAcesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", null));
		var lista = obterFora(ROTA_DO_ENVIO, tokenDeAcesso);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).isEqualTo("[]");
		// o painel do cliente na "ver como" só mostra o item se a função estiver ligada para ele
		assertThat(contem(menuDe(tokenDeAcesso), "envio-em-massa")).isFalse();
		ligar(B, true, "Liberado para o teste de envio");
		assertThat(contem(menuDe(tokenDeAcesso), "envio-em-massa")).isTrue();
	}

	@Test
	void numeros_de_whatsapp_tem_limite_numerico_ajustado_pela_equipe_com_motivo() {
		var url = "/api/equipe/clientes/" + B + "/acessos/numeros_whatsapp";
		assertThat(funcao(B, "numeros_whatsapp").get("limite").asInt()).isEqualTo(1);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"limite\":3}"))).as("sem motivo").isEqualTo(422);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"limite\":0,\"motivo\":\"Limite inválido\"}"))).isEqualTo(422);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"limite\":101,\"motivo\":\"Limite inválido\"}"))).isEqualTo(422);
		assertThat(status(pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"ligada\":true,\"limite\":3,\"motivo\":\"Campo que não é dela\"}"))).isEqualTo(422);
		var r = pedirFora("PUT", url, tokenDoDonoDaEquipe(), "{\"limite\":3,\"motivo\":\"Cliente com três recepções\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(funcao(B, "numeros_whatsapp").get("limite").asInt()).isEqualTo(3);
		assertThat(funcao(C, "numeros_whatsapp").get("limite").asInt()).as("o outro cliente fica no padrão").isEqualTo(1);
		// a função de liga não aceita limite, a de limite não aceita ligada
		assertThat(status(
				pedirFora("PUT", "/api/equipe/clientes/" + B + "/acessos/envio_em_massa", tokenDoDonoDaEquipe(), "{\"limite\":2,\"motivo\":\"Não é dela\"}")))
				.isEqualTo(422);
	}

	@Test
	void funcao_ou_cliente_que_nao_existem_dao_404() {
		assertThat(status(pedirFora("PUT", "/api/equipe/clientes/" + B + "/acessos/nao_existe", tokenDoDonoDaEquipe(),
				"{\"ligada\":true,\"motivo\":\"Qualquer coisa\"}")))
				.isEqualTo(404);
		assertThat(status(
				pedirFora("PUT", "/api/equipe/clientes/999/acessos/envio_em_massa", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"Qualquer coisa\"}")))
				.isEqualTo(404);
		assertThat(status(obterFora("/api/equipe/clientes/999/acessos", tokenDoDonoDaEquipe()))).isEqualTo(404);
	}

	@Test
	void cao5_2_o_responsavel_so_com_atendimento_exclusao_editar_recebe_a_funcao_ligada_e_perde_desligada() {
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (292, 'rita.b', 'rita.b', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (292, 'atendimento_exclusao', 'editar')");
		String tokenDeRita = tokenDoUsuario(292);
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeRita))).as("desligada").isEqualTo(403);
		ligar(B, true, "Liberado para o teste de envio");
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeRita))).as("ligada: o putIfAbsent a concede").isEqualTo(200);
		assertThat(status(pedirFora("POST", ROTA_DO_ENVIO + "/previa", tokenDeRita, "{}"))).as("no nível editar passa da permissão (o corpo vazio dá 422)")
				.isEqualTo(422);
		ligar(B, false, "Suspenso de novo");
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeRita))).isEqualTo(403);
	}

	@Test
	void cao_t_ligar_o_envio_em_massa_nao_destrava_nenhuma_outra_funcao_tecnica() {
		ligar(B, true, "Liberado para o teste de envio");
		assertThat(status(obterFora(ROTA_DO_ENVIO, tokenDeB))).isEqualTo(200);
		assertThat(status(obterFora("/api/atendimento/sugestoes", tokenDeB))).as("atendimento_sombra").isEqualTo(403);
		assertThat(status(obterFora("/api/atendimento/numeros/201/config", tokenDeB))).as("atendimento_config").isEqualTo(403);
		assertThat(status(obterFora("/api/conversas", tokenDeB))).as("conversas").isEqualTo(403);
		assertThat(status(obterFora("/api/logs", tokenDeB))).as("logs").isEqualTo(403);
	}
}
