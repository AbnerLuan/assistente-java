package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAP.6 e CAP.7 (spec P, D17): as rotas de conversa, mensagens e imagem saem com {@code Cache-Control: no-store} (dado de saúde nas conversas de estética) e o corpo de hoje; abrir o
 * detalhe de uma conversa numa sessão de acesso da equipe deixa uma linha {@code GET} na auditoria do cliente, e a lista não.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class ConversasSemCacheEVerComoTest extends BaseDoPainelDoCliente {

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-14T20:00:00", 1);
	}

	private String cache(org.springframework.test.web.servlet.MvcResult r) {
		return r.getResponse().getHeader("Cache-Control");
	}

	@Test
	void cap6_lista_detalhe_e_mensagens_saem_com_no_store_e_o_corpo_de_hoje() {
		for (String url : new String[]{"/api/atendimento/conversas", "/api/atendimento/conversas/211", "/api/atendimento/conversas/211/mensagens"}) {
			var r = obterFora(url, tokenDeB);
			assertThat(status(r)).as(url).isEqualTo(200);
			assertThat(cache(r)).as(url).contains("no-store");
		}
		assertThat(texto(obterFora("/api/atendimento/conversas/211/mensagens", tokenDeB))).contains("\"texto\":\"ola\"");
	}

	@Test
	void cap6_a_imagem_e_o_erro_de_conversa_inexistente_tambem_saem_sem_cache() {
		var inexistente = obterFora("/api/atendimento/conversas/999999", tokenDeB);
		assertThat(status(inexistente)).isEqualTo(404);
		assertThat(cache(inexistente)).contains("no-store");
		var imagem = obterFora("/api/atendimento/conversas/211/mensagens/999999/imagem", tokenDeB);
		assertThat(cache(imagem)).contains("no-store");
	}

	@Test
	void cap7_abrir_o_detalhe_no_acesso_da_equipe_grava_uma_linha_get_na_auditoria_de_b_e_a_lista_nao() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		String antes = comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2");
		assertThat(status(obterFora("/api/atendimento/conversas", acesso))).isEqualTo(200);
		assertThat(status(obterFora("/api/atendimento/conversas/211/mensagens", acesso))).isEqualTo(200);
		assertThat(status(obterFora("/api/cliente/painel", acesso))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2")).as("lista, mensagens e painel não viram linha")
				.isEqualTo(antes);

		assertThat(status(obterFora("/api/atendimento/conversas/211", acesso))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT metodo || '|' || rota || '|' || alvo || '|' || login || '|' || status || '|' || coalesce(usuario_id::text, 'sem')"
				+ " FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'GET'"))
				.isEqualTo("GET|/api/atendimento/conversas/{conversa_id}|{\"conversa_id\": 211}|equipe:dono|200|sem");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 1 AND metodo = 'GET'")).isEqualTo("0");
	}

	@Test
	void cap7_o_detalhe_que_nao_existe_ou_o_usuario_do_cliente_nao_deixam_linha() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora("/api/atendimento/conversas/999999", acesso))).isEqualTo(404);
		assertThat(status(obterFora("/api/atendimento/conversas/211", tokenDeB))).isEqualTo(200);
		assertThat(status(obterFora("/api/atendimento/conversas/211", tokenDoDonoDaEquipe()))).as("o membro na instalação: a conversa é de B").isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE metodo = 'GET'")).isEqualTo("0");
	}
}
