package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * QA adversarial do "ver como" e do no-store (spec P, D17, CAP.6, CAP.7): a auditoria do detalhe não guarda conteúdo nem telefone nem query, não deixa linha em A nem para recusa ou id
 * inexistente, vale para o modo editar e sob concorrência; o no-store cobre as respostas de erro, de escrita e as demais rotas com nome de contato.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class VerComoEAuditoriaQaTest extends BaseDoPainelDoCliente {

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-14T20:00:00", 1);
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		conversaComResposta(1, 111, 101, "5542999990021@s.whatsapp.net", "2026-10-14T20:00:00", 1);
	}

	private String linhasDeGet(long cliente) {
		return comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + cliente + " AND metodo = 'GET'");
	}

	@Test
	void cap7_no_acesso_editar_o_detalhe_tambem_grava_a_linha_com_o_login_da_equipe() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "conferir a conversa a pedido"));
		assertThat(status(obterFora("/api/atendimento/conversas/211", acesso))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT login FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'GET'")).isEqualTo("equipe:dono");
	}

	@Test
	void cap7_a_linha_nao_guarda_conteudo_telefone_nem_query_string() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora("/api/atendimento/conversas/211?token=SEGREDO-NA-QUERY&q=5542999990011", acesso))).isEqualTo(200);
		String linha = comoSuperusuario("SELECT row_to_json(a)::text FROM painel_auditoria a WHERE tenant_id = 2 AND metodo = 'GET'");
		assertThat(linha).contains("\"conversa_id\": 211").doesNotContain("SEGREDO-NA-QUERY").doesNotContain("5542999990011").doesNotContain("whatsapp.net")
				.doesNotContain("ola");
	}

	@Test
	void cap7_conversa_de_a_aberta_com_acesso_a_b_da_404_e_nao_deixa_linha_em_nenhum_dos_dois() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora("/api/atendimento/conversas/111", acesso))).isEqualTo(404);
		assertThat(linhasDeGet(1)).isEqualTo("0");
		assertThat(linhasDeGet(2)).isEqualTo("0");
	}

	@Test
	void cap7_id_malformado_nao_vira_linha_e_nunca_da_500() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		for (String id : new String[]{"abc", "-1", "0", "99999999999999999999", "211%20", "2e1", "%F0%9F%98%80"}) {
			assertThat(status(obterFora("/api/atendimento/conversas/" + id, acesso))).as(id).isBetween(400, 499);
		}
		assertThat(linhasDeGet(2)).isEqualTo("0");
	}

	@Test
	void cap7_no_maximo_uma_linha_por_conversa_a_cada_30_min_mesmo_em_paralelo() throws Exception {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		var pool = Executors.newFixedThreadPool(8);
		try {
			List<Callable<MvcResult>> tarefas = new ArrayList<>();
			for (int i = 0; i < 16; i++) {
				tarefas.add(() -> obterFora("/api/atendimento/conversas/211", acesso));
			}
			for (var f : pool.invokeAll(tarefas)) {
				assertThat(status(f.get())).isEqualTo(200);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(linhasDeGet(2)).as("uma leitura de dado de saúde sem linha de auditoria é falha de D17.4").isEqualTo("1");
		// 31 min depois a janela venceu: a abertura seguinte é a 2ª linha (e 5 min depois dela não há a 3ª)
		relogio.avancar(java.time.Duration.ofMinutes(31));
		assertThat(status(obterFora("/api/atendimento/conversas/211", acesso))).isEqualTo(200);
		assertThat(linhasDeGet(2)).isEqualTo("2");
		relogio.avancar(java.time.Duration.ofMinutes(5));
		assertThat(status(obterFora("/api/atendimento/conversas/211", acesso))).isEqualTo(200);
		assertThat(linhasDeGet(2)).isEqualTo("2");
	}

	@Test
	void cap7_depois_de_encerrar_o_acesso_o_token_nao_abre_mais_o_detalhe_nem_grava_linha() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		long id = acessoDoToken(acesso);
		pedirFora("DELETE", "/api/equipe/acessos/" + id, tokenDoDonoDaEquipe(), null);
		assertThat(status(obterFora("/api/atendimento/conversas/211", acesso))).isEqualTo(401);
		assertThat(linhasDeGet(2)).isEqualTo("0");
	}

	@Test
	void cap7_o_detalhe_aberto_pelo_proprio_membro_na_instalacao_ou_pelo_cliente_nao_deixa_linha() {
		assertThat(status(obterFora("/api/atendimento/conversas/111", tokenDoDonoDaEquipe()))).isEqualTo(200);
		assertThat(status(obterFora("/api/atendimento/conversas/211", tokenDeB))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE metodo = 'GET'")).isEqualTo("0");
	}

	@Test
	void cap6_no_store_nas_rotas_de_conversa_inclusive_erros_escritas_e_listas_com_nome_de_contato() {
		String[][] pedidos = {{"GET", "/api/atendimento/conversas?busca=Contato"}, {"GET", "/api/atendimento/conversas/211"},
				{"GET", "/api/atendimento/conversas/abc"},
				{"GET", "/api/atendimento/conversas/211/mensagens"}, {"GET", "/api/atendimento/conversas/999/mensagens"},
				{"GET", "/api/atendimento/conversas/211/mensagens/1/imagem"}, {"GET", "/api/atendimento/aguardando"},
				{"GET", "/api/atendimento/indicadores/sem-resposta"}, {"GET", "/api/atendimento/numeros/201/bloqueios"}, {"GET", "/api/cliente/inicio"},
				{"GET", "/api/cliente/painel"}};
		for (String[] p : pedidos) {
			var r = obterFora(p[1], tokenDeB);
			assertThat(r.getResponse().getHeader("Cache-Control")).as(p[0] + " " + p[1] + " -> " + status(r)).contains("no-store");
		}
		for (String url : new String[]{"/api/atendimento/conversas/211/estado", "/api/atendimento/conversas/211/mensagens"}) {
			var r = pedirFora("POST", url, tokenDeB, "{}");
			assertThat(r.getResponse().getHeader("Cache-Control")).as("POST " + url + " -> " + status(r)).contains("no-store");
		}
		var semToken = obterFora("/api/atendimento/conversas/211", null);
		assertThat(status(semToken)).isEqualTo(401);
		assertThat(semToken.getResponse().getHeader("Cache-Control")).contains("no-store");
	}
}
