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

/**
 * Spec O, O2 (CAO2.1, CAO2.2, CAO.T): a aba Qualidade da IA da ficha lê e opera o cliente pela sessão de acesso da equipe (F4), nas rotas de sugestões que já existem. B e C são
 * clientes que não são o da instalação, cada um com um número, uma conversa e uma sugestão do modo sombra com marca própria. O usuário de B, mesmo com todas as funções gravadas, nunca
 * alcança as rotas técnicas (403); a equipe, com o token do acesso a B, vê só B; em acesso só de ver a escrita é recusada; em acesso de editar a escrita acontece, fica na auditoria de B
 * e não toca em C.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta"})
class QualidadeDaIaEntreClientesTest extends TesteDaEquipe {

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
		sugestao(B, 201, 2001, 20001, "MARCA-DE-B");
		sugestao(C, 301, 3001, 30001, "MARCA-DE-C");
	}

	private static void sugestao(long cliente, long numero, long conversa, long pedido, String marca) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + numero + ", 'atend-" + numero + "', 'num-" + marca
						+ "', '5500000" + numero
						+ "', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, fuso, atualizado_em) VALUES (" + numero + ", 'desligado', 'America/Sao_Paulo', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversa + ", " + numero + ", '5500000" + conversa
						+ "@s.whatsapp.net', '"
						+ marca + "', 'individual', now())",
				"INSERT INTO atendimento_pedido (id, pedido_id, conversa_id, modo, iniciado_em, concluido_em, acao, mensagens_json, duracao_ms, http_status) VALUES ("
						+ pedido
						+ ", 'ped-" + marca + "', " + conversa + ", 'sombra', now(), now(), 'responder', '[\"resposta " + marca + "\"]'::jsonb, 100, 200)");
	}

	private static String modoDoNumero(long numero) {
		return comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + numero);
	}

	private static String avaliacaoDo(long pedido) {
		return comoSuperusuario("SELECT coalesce(avaliacao, '-') FROM atendimento_pedido WHERE id = " + pedido);
	}

	@Test
	void cao_t_o_usuario_do_cliente_nunca_alcanca_as_rotas_tecnicas_de_qualidade_da_ia() {
		assertThat(status(obterFora("/api/atendimento/sugestoes", tokenDeB))).isEqualTo(403);
		assertThat(status(obterFora("/api/atendimento/sugestoes/resumo", tokenDeB))).isEqualTo(403);
		assertThat(status(pedirFora("POST", "/api/atendimento/sugestoes/20001/avaliacao", tokenDeB, "{\"avaliacao\":\"boa\"}"))).isEqualTo(403);
		assertThat(status(pedirFora("PUT", "/api/atendimento/numeros/201/config", tokenDeB, "{\"modo\":\"sombra\"}"))).isEqualTo(403);
		assertThat(modoDoNumero(201)).isEqualTo("desligado");
		assertThat(avaliacaoDo(20001)).isEqualTo("-");
	}

	@Test
	void cao2_1_a_equipe_com_o_acesso_a_b_ve_so_as_sugestoes_de_b() {
		String token = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", null));
		var lista = obterFora("/api/atendimento/sugestoes", token);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains("MARCA-DE-B").doesNotContain("MARCA-DE-C");
		var resumo = obterFora("/api/atendimento/sugestoes/resumo", token);
		assertThat(status(resumo)).isEqualTo(200);
		assertThat(corpo(resumo).get("total").asLong()).isEqualTo(1);
		// o número do outro cliente não filtra nada de C
		var doNumeroDeC = obterFora("/api/atendimento/sugestoes?numero_id=301", token);
		assertThat(status(doNumeroDeC)).isEqualTo(200);
		assertThat(texto(doNumeroDeC)).doesNotContain("MARCA-DE-C").isEqualTo("[]");
		var numeros = obterFora("/api/numeros", token);
		assertThat(texto(numeros)).contains("num-MARCA-DE-B").doesNotContain("MARCA-DE-C");
	}

	@Test
	void cao2_1_o_acesso_a_c_ve_so_c_e_um_acesso_nao_vaza_para_o_outro() {
		String tokenC = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), C, "ver", null));
		var lista = obterFora("/api/atendimento/sugestoes", tokenC);
		assertThat(texto(lista)).contains("MARCA-DE-C").doesNotContain("MARCA-DE-B");
	}

	@Test
	void cao2_2_em_acesso_so_de_ver_ligar_o_modo_e_avaliar_sao_recusados() {
		String token = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", null));
		var modo = pedirFora("PUT", "/api/atendimento/numeros/201/config", token, "{\"modo\":\"sombra\"}");
		assertThat(status(modo)).isEqualTo(403);
		assertThat(texto(modo)).contains("somente_leitura");
		assertThat(status(pedirFora("POST", "/api/atendimento/sugestoes/20001/avaliacao", token, "{\"avaliacao\":\"boa\"}"))).isEqualTo(403);
		assertThat(modoDoNumero(201)).isEqualTo("desligado");
		assertThat(avaliacaoDo(20001)).isEqualTo("-");
	}

	@Test
	void cao2_2_a_equipe_liga_o_modo_acompanhado_com_acesso_de_editar_e_fica_na_auditoria_do_cliente() {
		String token = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "editar", "Ligar o modo acompanhado a pedido do cliente"));
		var modo = pedirFora("PUT", "/api/atendimento/numeros/201/config", token, "{\"modo\":\"sombra\"}");
		assertThat(status(modo)).isEqualTo(200);
		assertThat(modoDoNumero(201)).isEqualTo("sombra");
		assertThat(modoDoNumero(301)).isEqualTo("desligado");
		String linhas = comoSuperusuario(
				"SELECT string_agg(login || ' ' || metodo || ' ' || rota || ' ' || status, '|' ORDER BY id) FROM painel_auditoria WHERE tenant_id = " + B
						+ " AND metodo = 'PUT'");
		assertThat(linhas).isEqualTo("equipe:dono PUT /api/atendimento/numeros/{numero_id}/config 200");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + C + " AND metodo = 'PUT'")).isEqualTo("0");
		// e desliga de novo, com a outra linha na auditoria
		assertThat(status(pedirFora("PUT", "/api/atendimento/numeros/201/config", token, "{\"modo\":\"desligado\"}"))).isEqualTo(200);
		assertThat(modoDoNumero(201)).isEqualTo("desligado");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + B + " AND metodo = 'PUT' AND login = 'equipe:dono'"))
				.isEqualTo("2");
	}

	@Test
	void cao2_1_a_equipe_avalia_a_sugestao_de_b_com_acesso_de_editar_e_nao_alcanca_a_de_c() {
		String token = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "editar", "Avaliar as sugestões da semana"));
		assertThat(status(pedirFora("POST", "/api/atendimento/sugestoes/20001/avaliacao", token, "{\"avaliacao\":\"boa\",\"nota\":\"ok\"}"))).isEqualTo(200);
		assertThat(avaliacaoDo(20001)).isEqualTo("boa");
		var deC = pedirFora("POST", "/api/atendimento/sugestoes/30001/avaliacao", token, "{\"avaliacao\":\"ruim\"}");
		assertThat(status(deC)).isEqualTo(404);
		assertThat(avaliacaoDo(30001)).isEqualTo("-");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + C + " AND metodo = 'POST'")).isEqualTo("0");
	}
}
