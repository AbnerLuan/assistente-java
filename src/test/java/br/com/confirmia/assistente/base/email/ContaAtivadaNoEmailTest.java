package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;

/**
 * Spec Q1, A4 (CAQ1.3): o e-mail "conta ativada" sai de um remetente que não recebe resposta, então não pede "responda esta mensagem": manda falar com a gente pelo e-mail de contato e
 * pelo WhatsApp (se configurado) e, com assinatura em teste, diz que o teste grátis de 30 dias começa hoje (spec L: texto novo).
 */
class ContaAtivadaNoEmailTest {

	private static Email email(boolean emTeste, String whatsapp) {
		return ModelosDeEmail.contaAtivada("ana@clinica.exemplo", "Ana", "https://painel.exemplo/admin/login", "ativada:7", emTeste, whatsapp);
	}

	@Test
	void caq1_3_nao_pede_resposta_e_traz_os_contatos_e_a_linha_do_teste() {
		var e = email(true, "5511900000000");
		for (String corpo : new String[]{e.texto(), e.html()}) {
			assertThat(corpo).doesNotContain("responda esta mensagem").contains("Em caso de dúvida, fale com a gente:").contains(DadosDaEmpresa.PADRAO.email())
					.contains("https://wa.me/5511900000000").contains("Seu teste grátis de 30 dias começa hoje.");
		}
	}

	@Test
	void sem_assinatura_em_teste_nao_fala_do_teste() {
		var e = email(false, "5511900000000");
		assertThat(e.texto()).doesNotContain("teste grátis de 30 dias");
		assertThat(e.html()).doesNotContain("teste grátis de 30 dias");
	}

	@Test
	void sem_whatsapp_configurado_traz_so_o_e_mail_de_contato() {
		var e = email(true, null);
		assertThat(e.texto()).contains("Em caso de dúvida, fale com a gente: e-mail " + DadosDaEmpresa.PADRAO.email() + ".").doesNotContain("wa.me");
	}
}
