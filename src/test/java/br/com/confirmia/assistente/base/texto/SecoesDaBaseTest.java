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
}
