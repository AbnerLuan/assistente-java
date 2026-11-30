package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import tools.jackson.databind.JsonNode;

/**
 * Spec O, O6 (CAO6.1, CAO.T): os logs na ficha do cliente e o filtro "por cliente" em Administração. O log do servidor mistura clientes e o sistema; cada registro leva o cliente de quem
 * logou (V40). A leitura pela sessão de acesso da equipe a um cliente (a aba Técnico) só traz as linhas dele: nunca as do sistema nem as de outro cliente, mesmo que a tela mande
 * {@code cliente_id}. A leitura da instalação vê tudo; escolher um cliente é a rota da equipe com o cliente no caminho (nunca parâmetro: CAF2.19). O usuário do cliente (mesmo com todas as funções)
 * recebe 403. A auditoria por cliente é só do membro da equipe.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true"})
class LogsEntreClientesTest extends TesteDaEquipe {

	private static final long USUARIO_DE_B = 290;
	private static final long B = 2;
	private static final long C = 3;

	private String tokenDeB;

	@BeforeEach
	void semear() {
		criarCliente(B, "Cliente B", "ativo");
		criarCliente(C, "Cliente C", "ativo");
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + USUARIO_DE_B
				+ ", 'bia.b', 'bia.b', 'x', false, now(), now())");
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", '" + funcao + "', '"
					+ CatalogoDePermissoes.nivelMaximo(funcao) + "')");
		}
		PostgresDeTeste.compartilhado().semearComoDono(B, comandos.toArray(String[]::new));
		tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		comoSuperusuarioExecutar("DELETE FROM log_servidor",
				log("INFO", "origem.do.sistema", "sistema: subida do servidor", "NULL"),
				log("ERROR", "origem.do.sistema", "sistema: falha geral", "NULL"),
				log("INFO", "origem.b", "b: mensagem recebida", String.valueOf(B)),
				log("ERROR", "origem.b", "b: falha no envio", String.valueOf(B)),
				log("INFO", "origem.c", "c: mensagem recebida", String.valueOf(C)),
				log("WARNING", "origem.c", "c: aviso", String.valueOf(C)));
	}

	private static String log(String nivel, String origem, String mensagem, String cliente) {
		return "INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, cliente_id) VALUES (now(), '" + nivel + "', '" + origem + "', '" + mensagem
				+ "', " + cliente + ")";
	}

	private List<String> mensagens(String url, String token) {
		var r = obterFora(url, token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var lista = new ArrayList<String>();
		for (JsonNode item : corpo(r).get("itens")) {
			lista.add(item.get("mensagem").asString());
		}
		return lista;
	}

	private String acesso(long cliente) {
		return tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), cliente, "ver", null));
	}

	@Test
	void cao6_1_a_ficha_de_um_cliente_so_traz_as_linhas_dele_nunca_as_de_outro_nem_as_do_sistema() {
		assertThat(mensagens("/api/logs?limite=500", acesso(B))).containsExactlyInAnyOrder("b: mensagem recebida", "b: falha no envio");
		assertThat(mensagens("/api/logs?limite=500", acesso(C))).containsExactlyInAnyOrder("c: mensagem recebida", "c: aviso");
		// nível: o filtro vale dentro do cliente
		assertThat(mensagens("/api/logs?nivel=ERROR&limite=500", acesso(B))).containsExactly("b: falha no envio");
		assertThat(mensagens("/api/logs?nivel=WARNING&limite=500", acesso(C))).containsExactly("c: aviso");
		// período: sem registro no período, vazio (nunca cai nas linhas dos outros)
		assertThat(mensagens("/api/logs?desde=2099-01-01&limite=500", acesso(B))).isEmpty();
	}

	@Test
	void cao6_1_o_cliente_id_que_a_tela_mandar_na_sessao_de_acesso_nao_vale_e_a_busca_e_a_pagina_ficam_dentro_do_cliente() {
		String tokenDeAcessoB = acesso(B);
		assertThat(mensagens("/api/logs?cliente_id=" + C + "&limite=500", tokenDeAcessoB)).containsExactlyInAnyOrder("b: mensagem recebida",
				"b: falha no envio");
		// a busca por texto de outro cliente não acha nada na ficha de B
		assertThat(mensagens("/api/logs?busca=c%3A&limite=500", tokenDeAcessoB)).isEmpty();
		assertThat(mensagens("/api/logs?busca=sistema&limite=500", tokenDeAcessoB)).isEmpty();
		// a paginação por antes_de não atravessa para as linhas dos outros
		var primeira = obterFora("/api/logs?limite=1", tokenDeAcessoB);
		var proximo = corpo(primeira).get("proximo");
		assertThat(proximo.isNull()).isFalse();
		assertThat(mensagens("/api/logs?limite=5&antes_de=" + proximo.asLong(), tokenDeAcessoB)).hasSize(1).allMatch(m -> m.startsWith("b: "));
	}

	@Test
	void cao6_1_as_origens_da_ficha_sao_so_as_do_cliente() {
		var r = obterFora("/api/logs/origens", acesso(B));
		assertThat(status(r)).isEqualTo(200);
		var origens = new ArrayList<String>();
		corpo(r).get("itens").forEach(o -> origens.add(o.asString()));
		assertThat(origens).containsExactly("origem.b");
	}

	@Test
	void a_leitura_da_instalacao_ve_tudo_e_a_rota_da_equipe_escolhe_um_cliente_pelo_caminho() {
		String equipe = tokenDoDonoDaEquipe();
		assertThat(mensagens("/api/logs?limite=500", equipe)).hasSize(6);
		assertThat(mensagens("/api/equipe/clientes/" + B + "/logs?limite=500", equipe)).containsExactlyInAnyOrder("b: mensagem recebida", "b: falha no envio");
		assertThat(mensagens("/api/equipe/clientes/" + C + "/logs?nivel=WARNING&limite=500", equipe)).containsExactly("c: aviso");
		assertThat(mensagens("/api/equipe/clientes/" + C + "/logs?busca=sistema&limite=500", equipe)).isEmpty();
		var origens = obterFora("/api/logs/origens", equipe);
		assertThat(corpo(origens).get("itens").size()).isEqualTo(3);
		// cliente que não existe: 404; id ruim e filtro ruim: 422
		assertThat(status(obterFora("/api/equipe/clientes/999/logs", equipe))).isEqualTo(404);
		assertThat(status(obterFora("/api/equipe/clientes/0/logs", equipe))).isEqualTo(422);
		assertThat(status(obterFora("/api/equipe/clientes/abc/logs", equipe))).isEqualTo(422);
		assertThat(status(obterFora("/api/equipe/clientes/" + B + "/logs?nivel=FATAL", equipe))).isEqualTo(422);
	}

	@Test
	void cao_t_o_usuario_do_cliente_nunca_alcanca_os_logs_nem_a_rota_da_equipe_nem_com_todas_as_funcoes() {
		assertThat(status(obterFora("/api/logs", tokenDeB))).isEqualTo(403);
		assertThat(status(obterFora("/api/logs/origens", tokenDeB))).isEqualTo(403);
		for (long cliente : new long[]{B, C}) {
			var r = obterFora("/api/equipe/clientes/" + cliente + "/logs", tokenDeB);
			assertThat(status(r)).isEqualTo(403);
			assertThat(texto(r)).contains("master").doesNotContain("b: ").doesNotContain("c: ");
		}
		assertThat(status(obterFora("/api/logs", null))).isEqualTo(401);
		assertThat(status(obterFora("/api/equipe/clientes/" + B + "/logs", null))).isEqualTo(401);
	}

	@Test
	void cao_t_a_sessao_de_acesso_nao_usa_a_rota_da_equipe_para_ler_outro_cliente() {
		String acessoDeB = acesso(B);
		var r = obterFora("/api/equipe/clientes/" + C + "/logs", acessoDeB);
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).contains("master").doesNotContain("c: ");
		assertThat(status(obterFora("/api/equipe/clientes/" + B + "/auditoria", acessoDeB))).isEqualTo(403);
	}

	@Test
	void a_leitura_dos_logs_fica_na_auditoria_do_cliente_so_com_o_nome_dos_filtros() {
		obterFora("/api/equipe/clientes/" + B + "/logs?nivel=ERROR&busca=segredo-do-teste", tokenDoDonoDaEquipe());
		var alvo = comoSuperusuario("SELECT alvo::text FROM painel_auditoria WHERE rota = '/api/equipe/clientes/{id}/logs' ORDER BY id DESC LIMIT 1");
		assertThat(alvo).contains("cliente").contains("busca").doesNotContain("segredo-do-teste");
	}

	@Test
	void auditoria_por_cliente_traz_so_a_do_cliente_pedido_e_so_para_o_membro_da_equipe() {
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES (NULL, 'auditoria-de-b', 'PUT', '/api/numeros/{id}', NULL, 200, now())");
		PostgresDeTeste.compartilhado().semearComoDono(C,
				"INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES (NULL, 'auditoria-de-c', 'PUT', '/api/numeros/{id}', NULL, 200, now())");
		String equipe = tokenDoDonoDaEquipe();
		var deB = obterFora("/api/equipe/clientes/" + B + "/auditoria", equipe);
		assertThat(status(deB)).as(texto(deB)).isEqualTo(200);
		var logins = new ArrayList<String>();
		corpo(deB).get("itens").forEach(i -> logins.add(i.get("login").asString()));
		assertThat(logins).containsExactly("auditoria-de-b");
		var deC = new ArrayList<String>();
		corpo(obterFora("/api/equipe/clientes/" + C + "/auditoria", equipe)).get("itens").forEach(i -> deC.add(i.get("login").asString()));
		assertThat(deC).containsExactly("auditoria-de-c");
		// sem o filtro: a da própria instalação, sem as linhas de B nem de C
		var daInstalacao = new ArrayList<String>();
		corpo(obterFora("/api/auditoria", equipe)).get("itens").forEach(i -> daInstalacao.add(i.get("login").asString()));
		assertThat(daInstalacao).doesNotContain("auditoria-de-b", "auditoria-de-c");
		// cliente que não existe
		assertThat(status(obterFora("/api/equipe/clientes/999/auditoria", equipe))).isEqualTo(404);
		assertThat(status(obterFora("/api/equipe/clientes/0/auditoria", equipe))).isEqualTo(422);
		// nem o usuário do cliente nem a sessão de acesso alcançam o filtro
		assertThat(status(obterFora("/api/equipe/clientes/" + B + "/auditoria", tokenDeB))).isEqualTo(403);
		var comAcesso = obterFora("/api/equipe/clientes/" + C + "/auditoria", acesso(B));
		assertThat(status(comAcesso)).isEqualTo(403);
		assertThat(texto(comAcesso)).contains("master").doesNotContain("auditoria-de-c");
	}
}
