package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CAV.14 (e a D9 e a D12.1): o modelo da estética lido da pasta de recursos (versão 1, os arquivos do esqueleto, as regras de saúde) e a subida que falha alto
 * com um modelo malformado (JSON inválido, arquivo faltando ou vazio, versão ausente ou zero, nicho diferente da pasta, retomada que a regra da VR recusa).
 */
class ModelosDeNichoTest {

	@Test
	void cav14_1_a_estetica_v1_e_lida_dos_recursos_com_os_seis_arquivos() {
		var modelos = new ModelosDeNicho("classpath*:nichos");
		assertThat(modelos.lista()).containsExactly(Map.of("nicho", "estetica", "versao", 1, "nome", "Estética"));
		ModeloDeNicho m = modelos.modelo("estetica").orElseThrow();
		assertThat(m.versao()).isEqualTo(1);
		assertThat(m.instrucoes()).contains("## Papel e tom", "Qual procedimento te interessa?", "Já fez antes?", "Prefere manhã ou tarde?", "Qual seu nome?")
				.contains("a partir de", "avaliação gratuita", "dois horários", "parar");
		assertThat(m.base()).isNotBlank();
		assertThat(m.mensagemTransferencia()).isNotBlank();
		assertThat(m.tentativas()).extracting(t -> t.aposDias()).containsExactly(1, 3, 7);
		assertThat(modelos.modelo("nao-existe")).isEmpty();
	}

	@Test
	void cav14_2_as_regras_de_saude_da_d12_estao_no_arquivo_de_regras() {
		String regras = new ModelosDeNicho("classpath*:nichos").modelo("estetica").orElseThrow().regras();
		assertThat(regras).contains("contraindicação", "efeito colateral", "dose", "medicamento", "gravidez", "doença").contains("histórico clínico", "foto")
				.contains("pergunta_de_saude").contains("promete").contains("só o nome, o procedimento de interesse e a preferência de horário");
	}

	@Test
	void cav14_3_os_textos_da_retomada_sao_genericos_sem_procedimento_nem_nome_e_sem_link() {
		var tentativas = new ModelosDeNicho("classpath*:nichos").modelo("estetica").orElseThrow().tentativas();
		assertThat(tentativas).hasSize(3);
		for (var t : tentativas) {
			assertThat(t.texto()).doesNotContainIgnoringCase("botox").doesNotContainIgnoringCase("preenchimento").doesNotContainIgnoringCase("depilação")
					.doesNotContain("{").doesNotContain("%s");
		}
		assertThat(tentativas.getFirst().texto()).startsWith("Oi! Ficou alguma dúvida sobre a avaliação?");
	}

	@ParameterizedTest
	@ValueSource(strings = {"json-invalido", "sem-versao", "versao-zero", "nicho-diferente-da-pasta", "regras-vazia", "retomada-com-link",
			"retomada-nao-e-lista",
			"arquivo-faltando"})
	void cav14_4_modelo_malformado_derruba_a_subida(String caso) {
		assertThatThrownBy(() -> new ModelosDeNicho("classpath*:nichos-malformados/" + caso)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("modelo de nicho 'estetica'");
	}

	@Test
	void cav14_5_pasta_sem_modelos_e_uma_lista_vazia_e_nao_um_erro() {
		assertThat(new ModelosDeNicho("classpath*:nichos-que-nao-existem").lista()).isEqualTo(List.of());
	}
}
