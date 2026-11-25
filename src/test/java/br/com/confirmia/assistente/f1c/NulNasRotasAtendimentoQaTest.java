package br.com.confirmia.assistente.f1c;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.conversas.BaseDeConversas;

/**
 * QA da F1c, perfil ATENDIMENTO: toda rota que grava texto livre vindo da API responde 422 com o detail exato do NUL, e não grava. O NUL
 * vai como escape JSON (o corpo é montado por Jackson a partir de um char 0 de verdade).
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class NulNasRotasAtendimentoQaTest extends BaseDeConversas {

	private static final String DETAIL_NUL = "texto com caractere inválido (NUL)";
	private static final String NUL = "a" + (char) 0 + "b";

	private void exige422(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).path("detail").asString()).as(texto(r)).isEqualTo(DETAIL_NUL);
	}

	@Test
	void rn_f1c_nul_na_pergunta_da_assistente_tecnica_da_422() {
		exige422(post("/api/atendimento/assistente/perguntar", tokenDoDono(), mapa("pergunta", NUL)));
		assertThat(contar("SELECT count(*) FROM assistente_tecnica_mensagem")).isZero();
	}

	@Test
	void rn_f1c_nul_nos_textos_da_config_do_numero_da_422_e_nao_grava() {
		for (String campo : new String[]{"mensagem_transferencia", "ia_instrucoes", "ia_base", "ia_modelo"}) {
			var r = put("/api/atendimento/numeros/" + n1 + "/config", tokenDoDono(), mapa(campo, NUL));
			assertThat(status(r)).as(campo + ": " + texto(r)).isEqualTo(422);
			assertThat(corpo(r).path("detail").asString()).as(campo + ": " + texto(r)).isEqualTo(DETAIL_NUL);
		}
	}

	@Test
	void rn_f1c_nul_no_motivo_do_bloqueio_da_422() {
		exige422(post("/api/atendimento/numeros/" + n1 + "/bloqueios", tokenDoDono(), mapa("jid", "5511900000099", "motivo", NUL)));
		assertThat(contar("SELECT count(*) FROM bloqueio_contato")).isZero();
	}

	@Test
	void rn_f1c_nul_no_texto_enviado_pela_conversa_da_422_antes_de_falar_com_a_evolution() {
		long c = novaConversa(JID_A);
		// o envio já recusa o caractere de controle (o NUL entre eles) com o próprio detail, antes de gravar
		var r = post("/api/atendimento/conversas/" + c + "/mensagens", tokenDoDono(), mapa("chave", "0123456789abcdef0123456789abcdef", "texto", NUL));
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).path("detail").asString()).isEqualTo("texto com caractere de controle");
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().startsWith("/message/"));
	}

	@Test
	void rn_f1c_nul_na_nota_da_avaliacao_da_sugestao_da_422() {
		exige422(post("/api/atendimento/sugestoes/1/avaliacao", tokenDoDono(), mapa("avaliacao", "ruim", "nota", NUL)));
	}

	@Test
	void rn_f1c_nul_no_apelido_da_conversa_do_atendimento_da_422() {
		long c = novaConversa(JID_A);
		exige422(put("/api/conversas/" + c, tokenDoDono(), mapa("apelido", NUL)));
		exige422(post("/api/conversas", tokenDoDono(),
				mapa("jid", "5511900000066@s.whatsapp.net", "apelido", NUL, "destino_tipo", "MODULO", "destino_modulo", "atendimento")));
	}
}
