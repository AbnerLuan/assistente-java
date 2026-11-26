package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CAV.4 (unidade): a regra de frase inteira das palavras de saída (lista, acento, caixa, pontuação, frases que não casam). */
class PalavrasDeSaidaTest {

	private final PalavrasDeSaida palavras = new PalavrasDeSaida(PropriedadesDaRetomada.valoresDeSempre(true).palavrasDeSaida());

	@ParameterizedTest
	@ValueSource(strings = {"Não quero mais", "PARE!", "sair", "Sair.", "  pare  ", "NAO QUERO", "não   quero   mais", "Parar", "stop", "STOP!!!", "Chega",
			"Remover", "me tira da lista", "Me tira da lista!!!", "não me mande mais", "descadastrar", "sem interesse", "Não tenho interesse", "sair 😡",
			"NA\u0303O TENHO INTERESSE", "pare.", "\tsair\n"})
	void cav4_unidade_casa(String texto) {
		assertThat(palavras.pedeSaida(texto)).as(texto).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "!!!", "não", "mais", "não quero preenchimento, quero botox", "quero saber mais", "sair de casa agora",
			"pare de falar do preço",
			"não quero mais receber mensagens", "pare de me mandar mensagem por favor", "obrigada, pode parar", "parem", "saia",
			"SAIR SAIR SAIR SAIR SAIR SAIR SAIR SAIR SAIR"})
	void cav4_unidade_nao_casa(String texto) {
		assertThat(palavras.pedeSaida(texto)).as(texto).isFalse();
	}

	@Test
	void cav4_unidade_nulo_e_texto_enorme_nao_quebram() {
		assertThat(palavras.pedeSaida(null)).isFalse();
		assertThat(palavras.pedeSaida("a".repeat(1_000_000))).isFalse();
		assertThat(palavras.pedeSaida("sair" + " ".repeat(100_000))).as("o espaço é normalizado antes do limite de 40").isTrue();
		assertThat(palavras.pedeParaVoltar(null)).isFalse();
	}

	@Test
	void cav4_unidade_quero_receber() {
		assertThat(palavras.pedeParaVoltar("Quero receber!")).isTrue();
		assertThat(palavras.pedeParaVoltar("QUERO RECEBER")).isTrue();
		assertThat(palavras.pedeParaVoltar("quero receber o orçamento")).isFalse();
		assertThat(palavras.pedeParaVoltar("não quero receber")).isFalse();
	}

	@Test
	void cav4_unidade_a_lista_configurada_vale_no_lugar_da_padrao() {
		var so = new PalavrasDeSaida(List.of("Basta!"));
		assertThat(so.pedeSaida("basta")).isTrue();
		assertThat(so.pedeSaida("pare")).isFalse();
	}

	/** Observação do QA: "chega mais" é convite em português do Brasil ("venha cá"); a regra do " mais" final o trata como "chega". Falso positivo aceito (só perde uma retomada). */
	@Test
	void cav4_unidade_observacao_chega_mais_casa_como_chega_falso_positivo_aceito_pela_spec() {
		assertThat(palavras.pedeSaida("chega mais")).isTrue();
	}
}
