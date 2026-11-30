package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** CAZ.9 no ATENDIMENTO: a aba abre como "Deu Retorno". */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class TituloDoIndiceNoAtendimentoTest extends BaseDoTituloDoIndice {

	@Override
	String tituloEsperado() {
		return "Deu Retorno";
	}

	@Override
	String indiceEsperado() {
		return super.indiceEsperado().replace("<html ", "<html data-perfil=\"ATENDIMENTO\" ").replace("</head>",
				"<script>try{var t=localStorage.getItem('assistente.token'),p=localStorage.getItem('assistente.tema-da-equipe');"
						+ "if(t&&(p==='deu-retorno'||p==='deu-retorno-escuro'||p==='otimiza')&&JSON.parse(atob(t.split('.')[1].replace(/-/g,'+').replace(/_/g,'/'))).sub.indexOf('e:')===0)document.documentElement.setAttribute('data-tema',p)}catch(e){}</script></head>");
	}

	/** CAU5.22.1: o perfil vai no html desde a resposta; o tema nunca vem fixo (o script só repõe o gravado, e só com sessão guardada). */
	@Test
	void cau5_22_1_o_html_leva_o_perfil_e_nenhum_tema_fixo() throws Exception {
		var corpo = mvc.perform(MockMvcRequestBuilders.get("/admin/login")).andReturn().getResponse().getContentAsString();
		assertThat(corpo).contains("<html data-perfil=\"ATENDIMENTO\" lang=\"pt-BR\" data-beasties-container>").doesNotContain("data-tema=");
		assertThat(corpo).contains("localStorage.getItem('assistente.token')");
	}
}
