package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Spec N, CAN.2: o convite da equipe nunca diz "clínica". Com o nome do cliente, "de &lt;nome&gt;"; sem nome (o
 * {@code ConvitesDeAcesso} passa vazio quando não acha o cliente), "do seu negócio".
 */
class ConviteDoNegocioNoEmailTest {

	private static Email convite(String quem) {
		return ModelosDeEmail.conviteDaClinica("rita@exemplo.test", "Rita", quem, "https://painel.exemplo/convite#t=abc", "convite:1");
	}

	@Test
	void can2_sem_nome_do_cliente_diz_do_seu_negocio() {
		for (String vazio : new String[]{"", "   "}) {
			var e = convite(vazio);
			for (String corpo : new String[]{e.texto(), e.html()}) {
				assertThat(corpo).contains("usar o painel do Deu Retorno do seu negócio.").doesNotContainIgnoringCase("clínica")
						.doesNotContainIgnoringCase("clinica");
			}
		}
	}

	@Test
	void can2_com_nome_do_cliente_diz_de_nome_e_nao_fala_clinica() {
		var e = convite("Marcenaria   Aurora");
		assertThat(e.texto()).contains("usar o painel do Deu Retorno de Marcenaria Aurora.").doesNotContainIgnoringCase("clínica");
		assertThat(e.assunto()).doesNotContainIgnoringCase("clínica");
	}
}
