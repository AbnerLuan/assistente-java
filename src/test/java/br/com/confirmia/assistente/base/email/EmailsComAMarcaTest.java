package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Spec L (CAL.1 a CAL.4, CAL.6, CAL.7): os 11 modelos de {@code ModelosDeEmail} saem no mesmo molde, com as cores, o logo e o rodapé da marca. Só gera o texto: nenhum envio.
 */
class EmailsComAMarcaTest {

	static final String LINK = "https://painel.exemplo/admin/entrar?a=1&b=2#t=abc";

	/** Os 11 modelos, com os mesmos argumentos de uso (nome com "&lt;" e "&amp;" para provar o escape). */
	static Map<String, Email> todos() {
		var m = new LinkedHashMap<String, Email>();
		m.put("verificacao", ModelosDeEmail.verificacao("ana@exemplo.test", "Ana <b>&", LINK, "verificacao:1"));
		m.put("jaTemConta", ModelosDeEmail.jaTemConta("ana@exemplo.test", LINK, "https://painel.exemplo/admin/esqueci", "ja-tem-conta:1"));
		m.put("redefinicao", ModelosDeEmail.redefinicao("ana@exemplo.test", LINK, "redefinicao:1"));
		m.put("convite", ModelosDeEmail.convite("ana@exemplo.test", "Ana", LINK, "convite:1"));
		m.put("conviteDoNegocio", ModelosDeEmail.conviteDaClinica("ana@exemplo.test", "Ana", "Marcenaria Aurora", LINK, "convite:2"));
		m.put("avisoDaCota", ModelosDeEmail.avisoDaCota("equipe@exemplo.test", "2026-11", 3000));
		m.put("cadastroEnviado", ModelosDeEmail.cadastroEnviado("equipe@exemplo.test", "Marcenaria Aurora", 7, 2, LINK));
		m.put("limiteDeCadastros", ModelosDeEmail.limiteDeCadastros("equipe@exemplo.test", "2026-11-29", 50));
		m.put("contaAtivadaEmTeste", ModelosDeEmail.contaAtivada("ana@exemplo.test", "Ana", LINK, "ativada:7", true, "5511900000000"));
		m.put("contaAtivadaSemTeste", ModelosDeEmail.contaAtivada("ana@exemplo.test", "Ana", LINK, "ativada:8", false, null));
		m.put("cadastroRecusado", ModelosDeEmail.cadastroRecusado("ana@exemplo.test", "Ana", "recusado:7"));
		m.put("aviso",
				ModelosDeEmail.aviso("equipe@exemplo.test", "Deu Retorno: aviso", "aviso:1", "Pagamento em atraso", "A cobrança de 2026-11 não foi paga."));
		m.put("alertaDaEquipe", ModelosDeEmail.alertaDaEquipe("equipe@exemplo.test", "Deu Retorno: Marcenaria Aurora precisa de atenção",
				"Cliente Marcenaria Aurora: WhatsApp desconectado.", "https://app.exemplo/admin/equipe/clientes/7", "alerta:7:desconectado:2026-11-29"));
		return m;
	}

	@Test
	void cal1_a_cal4_todos_os_modelos_seguem_a_marca() {
		todos().forEach(RegrasDaMarcaNoEmail::conferir);
	}

	@Test
	void cal2_quem_tem_botao_tem_o_endereco_do_link_tambem_em_texto() {
		for (String nome : new String[]{"verificacao", "redefinicao", "convite", "conviteDoNegocio", "cadastroEnviado", "contaAtivadaEmTeste",
				"contaAtivadaSemTeste"}) {
			RegrasDaMarcaNoEmail.conferirLinkEmTexto(nome, todos().get(nome), LINK);
		}
		RegrasDaMarcaNoEmail.conferirLinkEmTexto("alertaDaEquipe", todos().get("alertaDaEquipe"), "https://app.exemplo/admin/equipe/clientes/7");
		for (String nome : new String[]{"avisoDaCota", "limiteDeCadastros", "cadastroRecusado", "aviso"}) {
			assertThat(todos().get(nome).html()).as(nome).doesNotContain("bgcolor=\"#FF5A36\"");
		}
	}

	/** CAL.4 nos textos que quem chama passa ao modelo: nenhum literal de produção manda "responder" (o remetente é nao-responda@, sem reply_to garantido). */
	@Test
	void cal4_nenhum_texto_de_quem_chama_pede_resposta() throws java.io.IOException {
		var pedidos = java.util.regex.Pattern.compile("\"[^\"\\n]*\\b[Rr]esponda (este|esta|essa|esse|a nós|à gente)\\b[^\"\\n]*\"");
		try (var arquivos = java.nio.file.Files.walk(java.nio.file.Path.of("src", "main", "java"))) {
			for (var arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				assertThat(pedidos.matcher(java.nio.file.Files.readString(arquivo)).find()).as(arquivo.toString()).isFalse();
			}
		}
	}

	@Test
	void cal2_o_nome_continua_escapado_no_html() {
		var e = todos().get("verificacao");
		assertThat(e.html()).contains("Ana &lt;b&gt;&amp;!").doesNotContain("Ana <b>");
		assertThat(e.texto()).contains("Olá, Ana <b>&!");
	}

	@Test
	void cal2_a_estrutura_e_de_tabela_com_largura_maxima_de_560() {
		for (var e : todos().entrySet()) {
			assertThat(e.getValue().html()).as(e.getKey()).contains("<table").contains("max-width:560px").contains("Sora,Arial,sans-serif")
					.contains("Inter,Arial,sans-serif").contains("color-scheme");
		}
	}

	@Test
	void cal6_o_texto_puro_segue_igual_ao_de_antes() {
		assertThat(todos().get("verificacao").texto()).isEqualTo("Olá, Ana <b>&!\n\n"
				+ "Para ativar seu cadastro no Deu Retorno, confirme este e-mail. O link vale por 24 horas e só pode ser usado uma vez.\n\n"
				+ "Confirmar meu e-mail: " + LINK + "\n\nSe não foi você, ignore esta mensagem: nada foi criado.\n");
		assertThat(todos().get("avisoDaCota").texto()).isEqualTo("Cota de e-mails em 80%\n\n"
				+ "O período 2026-11 passou de 80% do limite de 3000 e-mails. Ao chegar no limite, os cadastros param de receber e-mail.\n\nAviso automático.\n");
		assertThat(todos().get("redefinicao").texto()).isEqualTo("Redefinir sua senha\n\n"
				+ "Recebemos um pedido para redefinir a senha deste e-mail. O link vale por 1 hora e só pode ser usado uma vez.\n\n"
				+ "Escolher uma senha nova: " + LINK + "\n\nSe não foi você, ignore esta mensagem: sua senha continua a mesma.\n");
	}

	@Test
	void cal6_o_recusado_manda_falar_com_a_gente_em_vez_de_responder() {
		var e = todos().get("cadastroRecusado");
		for (String corpo : new String[]{e.texto(), e.html()}) {
			assertThat(corpo)
					.contains(
							"Não conseguimos ativar a sua conta agora. Se quiser conversar sobre isso, fale com a gente: " + ModelosDeEmail.empresa().email());
		}
	}

	@Test
	void cal7_conta_ativada_traz_o_proximo_passo() {
		var e = todos().get("contaAtivadaEmTeste");
		for (String corpo : new String[]{e.texto(), e.html()}) {
			assertThat(corpo).contains("Sua conta está ativa, Ana!").contains("Entre no painel e conecte o seu WhatsApp. Leva 2 minutos, com o celular na mão.")
					.contains("Seu teste grátis de 30 dias começa hoje.").contains("Entrar no painel").contains("https://wa.me/5511900000000")
					.contains(ModelosDeEmail.empresa().email());
		}
		var sem = todos().get("contaAtivadaSemTeste");
		assertThat(sem.texto()).doesNotContain("teste grátis").doesNotContain("wa.me");
		assertThat(sem.html()).doesNotContain("teste grátis");
	}

	/** Spec CN, CN2: todo e-mail leva, abaixo do rodapé da marca, a linha pequena com a razão social, o CNPJ e a cidade, da fonte única. */
	@Test
	void cn2_todo_email_leva_a_identificacao_da_empresa_no_rodape() {
		todos().forEach((nome, e) -> {
			assertThat(e.html()).as(nome).contains("data-empresa>Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Curitiba/PR</td>");
			// abaixo do rodapé atual (marca e e-mail de contato), em fonte menor
			assertThat(e.html().indexOf("data-empresa")).as(nome).isGreaterThan(e.html().indexOf("Atendimento que dá retorno."));
			assertThat(e.html()).as(nome).contains("font-size:11px");
		});
	}
}
