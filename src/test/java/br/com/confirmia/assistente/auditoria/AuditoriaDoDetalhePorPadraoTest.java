package br.com.confirmia.assistente.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;
import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.seguranca.Sessao;

/**
 * Spec P, D17.4: a auditoria de leitura do detalhe decide pelo padrão do handler que o Spring resolveu, não pela forma crua da URI (barra dupla, {@code ;x=1}, {@code /./},
 * encoding): qualquer URI que chegue ao handler do detalhe numa sessão de acesso deixa a linha, e a falha ao gravar continua dando 500 sem o conteúdo.
 */
class AuditoriaDoDetalhePorPadraoTest {

	private static final String PADRAO = "/api/atendimento/conversas/{conversa_id}";

	private static Sessao sessaoDeAcesso() {
		var equipe = new SessaoDaEquipe(1, "dono", PapelDaEquipe.DONO, 7L, ModoDeAcesso.VER);
		return new Sessao(null, "equipe:dono", false, null, 0, null, equipe);
	}

	private static MockHttpServletResponse chamar(Auditoria auditoria, String uri) throws Exception {
		var filtro = new AuditoriaDeEscritas(auditoria);
		var req = new MockHttpServletRequest("GET", uri);
		req.setRequestURI(uri);
		var resp = new MockHttpServletResponse();
		filtro.doFilter(req, resp, (rq, rs) -> {
			// o Spring resolveu o handler do detalhe, qualquer que seja a forma da URI
			rq.setAttribute(Sessao.ATRIBUTO, sessaoDeAcesso());
			rq.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, PADRAO);
			rq.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("conversa_id", "211"));
			rs.getOutputStream().write("{\"conteudo\":\"SEGREDO-SAUDE\"}".getBytes(StandardCharsets.UTF_8));
		});
		return resp;
	}

	@Test
	void d17_4_toda_forma_de_uri_que_chega_ao_handler_do_detalhe_grava_a_linha() throws Exception {
		for (String uri : new String[]{"/api/atendimento/conversas/211", "/api/atendimento//conversas/211", "/api/atendimento/conversas//211",
				"/api/atendimento/conversas/211;x=1", "/api/atendimento/conversas;x=1/211", "/api/atendimento/conversas/./211",
				"/api/atendimento/%63onversas/211", "/api/atendimento/conversas/%32%31%31", "/api/atendimento/conversas/211/",
				"/api/./atendimento/conversas/211", "/api/atendimento/Conversas/211"}) {
			var auditoria = mock(Auditoria.class);
			var resp = chamar(auditoria, uri);
			verify(auditoria).registrarLeituraDoAcesso(any(), eq("GET"), eq(PADRAO), any(), anyInt(), any());
			assertThat(resp.getStatus()).as(uri).isEqualTo(200);
		}
	}

	@Test
	void d17_4_a_falha_ao_gravar_da_500_sem_o_conteudo_em_qualquer_forma_de_uri() throws Exception {
		for (String uri : new String[]{"/api/atendimento/conversas/211", "/api/atendimento//conversas/211", "/api/atendimento/conversas/./211",
				"/api/atendimento/conversas/211;x=1"}) {
			var auditoria = mock(Auditoria.class);
			org.mockito.Mockito.doThrow(new IllegalStateException("fora do ar")).when(auditoria).registrarLeituraDoAcesso(any(), any(), any(), any(), anyInt(),
					any());
			var resp = chamar(auditoria, uri);
			assertThat(resp.getStatus()).as(uri).isEqualTo(500);
			assertThat(resp.getContentAsString()).as(uri).doesNotContain("SEGREDO-SAUDE");
		}
	}

	@Test
	void d17_4_outra_rota_get_nao_grava_linha() throws Exception {
		var auditoria = mock(Auditoria.class);
		var filtro = new AuditoriaDeEscritas(auditoria);
		var req = new MockHttpServletRequest("GET", "/api/atendimento/conversas");
		var resp = new MockHttpServletResponse();
		filtro.doFilter(req, resp, (rq, rs) -> {
			rq.setAttribute(Sessao.ATRIBUTO, sessaoDeAcesso());
			rq.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/atendimento/conversas");
		});
		verify(auditoria, never()).registrarLeituraDoAcesso(any(), any(), any(), any(), anyInt(), any());
	}
}
