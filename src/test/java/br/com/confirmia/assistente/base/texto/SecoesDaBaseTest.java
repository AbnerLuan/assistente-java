package br.com.confirmia.assistente.base.texto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.texto.SecoesDaBase.Secao;

/**
 * Spec I, I4: as seções guiadas da base (CAI4.2 nas regras de cópia, CAI4.3 em "tem serviços" e CAI4.4 na ordem). Texto sintético, sem dado real.
 */
class SecoesDaBaseTest {

	@Test
	void cai44_compor_poe_as_secoes_na_ordem_definida_e_so_as_preenchidas() {
		var secoes = SecoesDaBase.ler(null);
		secoes.put(Secao.OUTRAS, "Aberto de segunda a sexta");
		secoes.put(Secao.PAGAMENTO, "Pix");
		secoes.put(Secao.SERVICOS, "Limpeza de pele: R$ 150");
		assertThat(SecoesDaBase.compor(secoes))
				.isEqualTo("## Serviços e preços\nLimpeza de pele: R$ 150\n\n## Formas de pagamento\nPix\n\n## Outras informações\nAberto de segunda a sexta");
	}

	@Test
	void ler_e_compor_dao_o_mesmo_texto_e_nada_que_foi_escrito_se_perde() {
		String base = "## Serviços e preços\nA\n\n## Endereço e como chegar\nB";
		assertThat(SecoesDaBase.compor(SecoesDaBase.ler(base))).isEqualTo(base);
		assertThat(SecoesDaBase.ler("texto solto de antes").get(Secao.OUTRAS)).isEqualTo("texto solto de antes");
		assertThat(SecoesDaBase.ler("## Serviços e preços (a partir de)\nA\n## Endereço e horário\nB").get(Secao.ENDERECO)).isEqualTo("B");
		assertThat(SecoesDaBase.ler("## Serviços e preços\nA\n## Outro título\nB").get(Secao.SERVICOS)).isEqualTo("A\n## Outro título\nB");
	}

	@Test
	void cai43_serviços_precisam_de_texto_de_verdade() {
		assertThat(SecoesDaBase.temServicos(null)).isFalse();
		assertThat(SecoesDaBase.temServicos("")).isFalse();
		assertThat(SecoesDaBase.temServicos("## Perguntas frequentes\nQuanto custa?")).isFalse();
		assertThat(SecoesDaBase.temServicos("## Serviços e preços (a partir de)\n- [A ESCREVER: procedimento 1]: R$ [valor]")).isFalse();
		assertThat(SecoesDaBase.temServicos("## Serviços e preços\nLimpeza de pele: R$ 150")).isTrue();
	}

	@Test
	void cai42_semear_preenche_so_o_que_esta_vazio_ou_com_marcador_e_nunca_troca_o_escrito() {
		String semeada = SecoesDaBase.semear(null, "Limpeza: R$ 150", "Quanto dura? 40 min", "Seg a sex, 9h às 18h", false);
		assertThat(semeada).isEqualTo(
				"## Serviços e preços\nLimpeza: R$ 150\n\n## Perguntas frequentes\nQuanto dura? 40 min\n\n## Outras informações\nHorário de atendimento: Seg a sex, 9h às 18h");
		// o que o cliente escreveu fica como está, mesmo com resposta antiga diferente
		String escrita = "## Serviços e preços\nDepilação: R$ 90";
		assertThat(SecoesDaBase.semear(escrita, "Limpeza: R$ 150", null, null, false)).isEqualTo(escrita);
		// o marcador do modelo conta como vazio
		assertThat(SecoesDaBase.semear("## Serviços e preços (a partir de)\n- [A ESCREVER]", "Limpeza: R$ 150", null, null, false))
				.isEqualTo("## Serviços e preços\nLimpeza: R$ 150");
		// com grade de horários, o horário em texto não entra; "Outras informações" escrita não é trocada
		assertThat(SecoesDaBase.semear(null, null, null, "Seg a sex", true)).isNull();
		assertThat(SecoesDaBase.semear("## Outras informações\nJá escrito", null, null, "Seg a sex", false)).isEqualTo("## Outras informações\nJá escrito");
	}

	@Test
	void cau14a1_titulo_com_marcas_caixa_e_acento_diferentes_vale_como_a_secao() {
		for (String titulo : new String[]{"## Serviços e preços", "### Serviços", "# Serviços", "#### Serviços e preços", "Serviços:", "**Serviços e preços**",
				"**Serviços:**",
				"**Serviços**:", "SERVIÇOS E PREÇOS", "servicos e precos", "  ###   Servicos  e   Precos  :  ", "Serviços e preços (a partir de)"}) {
			var secoes = SecoesDaBase.ler("Bem-vindo\n" + titulo + "\nLimpeza de pele: R$ 150\nOutro: R$ 90");
			assertThat(secoes.get(Secao.SERVICOS)).as(titulo).isEqualTo("Limpeza de pele: R$ 150\nOutro: R$ 90");
			assertThat(secoes.get(Secao.OUTRAS)).as(titulo).isEqualTo("Bem-vindo");
			assertThat(SecoesDaBase.temServicos("Bem-vindo\n" + titulo + "\nLimpeza de pele: R$ 150")).as(titulo).isTrue();
		}
	}

	@Test
	void cau14a2_a_mesma_tolerancia_vale_para_todas_as_secoes_e_apelidos() {
		var esperado = new java.util.LinkedHashMap<String, Secao>();
		esperado.put("### Perguntas frequentes", Secao.PERGUNTAS);
		esperado.put("PERGUNTAS:", Secao.PERGUNTAS);
		esperado.put("**Endereço e como chegar**", Secao.ENDERECO);
		esperado.put("endereco:", Secao.ENDERECO);
		esperado.put("# Endereço e horário", Secao.ENDERECO);
		esperado.put("## Formas de Pagamento", Secao.PAGAMENTO);
		esperado.put("**PAGAMENTO**", Secao.PAGAMENTO);
		esperado.put("### Outras informações", Secao.OUTRAS);
		esperado.put("OUTRAS INFORMACOES:", Secao.OUTRAS);
		for (var e : esperado.entrySet()) {
			assertThat(SecoesDaBase.tituloDe(e.getKey())).as(e.getKey()).isEqualTo(e.getValue());
			assertThat(SecoesDaBase.ler("Antes\n" + e.getKey() + "\nTexto da seção").get(e.getValue()).endsWith("Texto da seção")).as(e.getKey()).isTrue();
		}
	}

	@Test
	void cau14a3_linha_comum_que_so_comeca_com_o_titulo_nao_e_titulo() {
		for (String linha : new String[]{"Serviços de manutenção estão inclusos no plano.", "Serviços: limpeza de pele", "##### Serviços", "Nossos serviços",
				"- Serviços", "Pagamento em até 6 vezes", "",
				"###", "**", ":", "* Pagamento", "* Serviços"}) {
			assertThat(SecoesDaBase.tituloDe(linha)).as(linha).isNull();
		}
		// espaço não separável (texto colado) vale como espaço, igual ao front
		assertThat(SecoesDaBase.tituloDe("Serviços e preços ")).isEqualTo(Secao.SERVICOS);
		assertThat(SecoesDaBase.temServicos("Serviços \nLimpeza de pele R$ 150")).isTrue();
		var secoes = SecoesDaBase.ler("Serviços de manutenção estão inclusos no plano.\nPagamento em até 6 vezes");
		assertThat(secoes.get(Secao.OUTRAS)).isEqualTo("Serviços de manutenção estão inclusos no plano.\nPagamento em até 6 vezes");
		assertThat(SecoesDaBase.temServicos("Serviços de manutenção estão inclusos no plano.")).isFalse();
		// compor continua gravando o título canônico
		assertThat(SecoesDaBase.compor(SecoesDaBase.ler("### Serviços\nA"))).isEqualTo("## Serviços e preços\nA");
	}

	@Test
	void cau5_14_4_limite_de_5000_por_secao_conta_so_a_secao_que_passou() {
		String cinco = "a".repeat(5000);
		assertThat(SecoesDaBase.secaoAcimaDoLimite("## Serviços e preços\n" + cinco + "\n\n## Formas de pagamento\n" + cinco)).isNull();
		assertThat(SecoesDaBase.secaoAcimaDoLimite("## Serviços e preços\n" + cinco + "\n\n## Formas de pagamento\n" + cinco + "b")).isEqualTo(Secao.PAGAMENTO);
		assertThat(SecoesDaBase.secaoAcimaDoLimite("## Serviços e preços\n" + cinco + "b\n## Outras informações\n" + cinco + "b")).isEqualTo(Secao.SERVICOS);
		// pontos de código, não unidades do UTF-16
		assertThat(SecoesDaBase.secaoAcimaDoLimite("## Serviços e preços\n" + "\uD83D\uDE00".repeat(5000))).isNull();
		assertThat(SecoesDaBase.secaoAcimaDoLimite(null)).isNull();
		assertThat(SecoesDaBase.secaoAcimaDoLimite(" ")).isNull();
	}

	@Test
	void cau5_14_5_bloco_unico_e_texto_todo_em_outras_ou_outras_acima_do_limite() {
		// texto solto e título só de "Outras informações": bloco único
		assertThat(SecoesDaBase.blocoUnico("Fazemos limpeza de pele por R$ 150. Aberto de seg a sex.")).isTrue();
		assertThat(SecoesDaBase.blocoUnico("## Outras informações\nTudo junto")).isTrue();
		// distribuído em seções, mesmo que "Outras" também tenha texto: não é bloco único
		assertThat(SecoesDaBase.blocoUnico("## Serviços e preços\nA\n\n## Outras informações\nB")).isFalse();
		assertThat(SecoesDaBase.blocoUnico("## Formas de pagamento\nPix")).isFalse();
		// "Outras" acima de 5.000 é bloco único mesmo com outra seção preenchida
		assertThat(SecoesDaBase.blocoUnico("## Serviços e preços\nA\n\n## Outras informações\n" + "x".repeat(5001))).isTrue();
		assertThat(SecoesDaBase.blocoUnico("## Serviços e preços\nA\n\n## Outras informações\n" + "x".repeat(5000))).isFalse();
		// vazio, só espaço (base apagada e salva) e nunca gravada não são bloco único
		assertThat(SecoesDaBase.blocoUnico(null)).isFalse();
		assertThat(SecoesDaBase.blocoUnico(" ")).isFalse();
		assertThat(SecoesDaBase.blocoUnico("")).isFalse();
		// a base antiga com "### Serviços" já é lida como seção (U14a): não é bloco único
		assertThat(SecoesDaBase.blocoUnico("### Serviços\nLimpeza")).isFalse();
	}
}
