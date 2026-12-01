package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.nicho.ModeloDeNicho;
import br.com.confirmia.assistente.atendimento.nicho.ModelosPublicados;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec U5, lote 7, U19c (CAU5.19.3): os exemplos do modelo do segmento no formato de {@code SecoesDaBase}, sem os marcadores de "a escrever"; a escolha do modelo; e a falha que
 * nunca derruba a configuração. Texto sintético.
 */
class ExemplosDasSecoesTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void marcador_com_texto_vira_o_texto_qualquer_colchete_some_e_as_pontas_das_linhas_ficam_limpas() {
		assertThat(ExemplosDasSecoes.limpo("- [A JU ESCREVE: procedimento 1]: a partir de R$ [A JU ESCREVE: valor]"))
				.isEqualTo("- procedimento 1: a partir de R$ valor");
		assertThat(ExemplosDasSecoes.limpo("- Endereço: [A JU ESCREVE]\n- Horário: [A JU ESCREVE]")).isEqualTo("- Endereço:\n- Horário:");
		// qualquer [..] de 1 a 80 caracteres é marcador, como em SecoesDaBase e na aplicação do modelo
		assertThat(ExemplosDasSecoes.limpo("Texto [outro colchete] segue.")).isEqualTo("Texto  segue.");
		assertThat(ExemplosDasSecoes.limpo("Preço [JU: confirmar valor]")).isEqualTo("Preço confirmar valor");
	}

	@Test
	void so_as_secoes_que_o_modelo_escreve_entram_com_as_chaves_do_painel_na_ordem_da_base() throws Exception {
		String base = "## Serviços e preços (a partir de)\n- [A JU ESCREVE: corte]: R$ [A JU ESCREVE: valor]\n\n## Endereço e horário\n- Endereço: [A JU ESCREVE]\n\n"
				+ "## Formas de pagamento\nPix e cartão.";
		var saida = ExemplosDasSecoes.doModelo(base);
		assertThat(JSON.writeValueAsString(saida))
				.isEqualTo("{\"servicos\":\"- corte: R$ valor\",\"endereco\":\"- Endereço:\",\"pagamento\":\"Pix e cartão.\"}");
	}

	@Test
	void base_vazia_nao_da_exemplo_nenhum() throws Exception {
		assertThat(JSON.writeValueAsString(ExemplosDasSecoes.doModelo(""))).isEqualTo("{}");
	}

	private static ModeloDeNicho modelo(String base) {
		return new ModeloDeNicho("estetica", 2, "Estética", "i", base, List.of(), "m", "r");
	}

	@Test
	void a_versao_gravada_so_vale_para_o_segmento_do_proprio_numero_e_sem_nicho_no_numero_vale_o_publicado_do_segmento_da_conta() {
		var configs = mock(ConfigDoAtendimento.class);
		var modelos = mock(ModelosPublicados.class);
		var camadas = mock(CamadasDaIa.class);
		var exemplos = new ExemplosDasSecoes(configs, modelos, camadas);
		// o número não tem nicho, mas guarda uma versão: ela não vale para o segmento da conta
		var semNicho = mock(ConfigDoAtendimento.Config.class);
		when(semNicho.nicho()).thenReturn(null);
		when(semNicho.nichoVersao()).thenReturn(1);
		when(configs.config(5L)).thenReturn(semNicho);
		when(camadas.segmentoDoClienteAtual()).thenReturn(Optional.of("estetica"));
		when(modelos.publicado("estetica")).thenReturn(Optional.of(modelo("## Formas de pagamento\nPix.")));

		assertThat(exemplos.de(5).pagamento()).isEqualTo("Pix.");
		verify(modelos, never()).daVersao(anyString(), anyInt());

		// com o nicho no número, vale a versão gravada
		var comNicho = mock(ConfigDoAtendimento.Config.class);
		when(comNicho.nicho()).thenReturn("estetica");
		when(comNicho.nichoVersao()).thenReturn(1);
		when(configs.config(6L)).thenReturn(comNicho);
		when(modelos.daVersao("estetica", 1)).thenReturn(Optional.of(modelo("## Formas de pagamento\nCartão.")));
		assertThat(exemplos.de(6).pagamento()).isEqualTo("Cartão.");
	}

	@Test
	void qualquer_falha_ao_montar_os_exemplos_devolve_vazio_sem_derrubar_a_configuracao() {
		var configs = mock(ConfigDoAtendimento.class);
		when(configs.config(anyLong())).thenThrow(new IllegalStateException("banco fora"));
		var exemplos = new ExemplosDasSecoes(configs, mock(ModelosPublicados.class), mock(CamadasDaIa.class));
		assertThat(exemplos.de(5)).isEqualTo(ExemplosDasSecoes.Exemplos.VAZIO);

		var camadas = mock(CamadasDaIa.class);
		var outraConfigs = mock(ConfigDoAtendimento.class);
		when(outraConfigs.config(anyLong())).thenReturn(mock(ConfigDoAtendimento.Config.class));
		when(camadas.segmentoDoClienteAtual()).thenThrow(new IllegalStateException("função fora"));
		assertThat(new ExemplosDasSecoes(outraConfigs, mock(ModelosPublicados.class), camadas).de(5)).isEqualTo(ExemplosDasSecoes.Exemplos.VAZIO);
	}
}
