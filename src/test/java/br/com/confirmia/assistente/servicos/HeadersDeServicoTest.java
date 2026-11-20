package br.com.confirmia.assistente.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA05.9: o {@code validar_headers} do Python (rotas.py:1206-1228), unitário: cada regra com a sua mensagem exata. A
 * mensagem é o texto do {@code ValueError} do Python, com o nome no formato do {@code repr} (D9).
 *
 * <p>
 * Interface de produção esperada: {@code servicos.HeadersDeServico} com
 * {@code static Map<String, String> validar(Map<String, String> headers)} (devolve um {@code LinkedHashMap} na mesma
 * ordem, com os valores sem os espaços e tabs das pontas) e {@code IllegalArgumentException(mensagem)} na primeira
 * violação, na ordem dos cabeçalhos. Na API, a mensagem vai no 422 como {@code "Value error, " + mensagem}, type
 * {@code value_error}, loc {@code ["body","headers"]}.
 */
class HeadersDeServicoTest {

	private static final String CONTROLE = "tem caracteres de controle (quebra de linha, \\x00...)";
	private static final String ASCII = "tem caracteres fora do ASCII (acentos, emoji): o cliente HTTP não consegue enviá-lo";

	private static Map<String, String> h(String... pares) {
		var m = new LinkedHashMap<String, String>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put(pares[i], pares[i + 1]);
		}
		return m;
	}

	private static void recusa(Map<String, String> headers, String mensagem) {
		assertThatThrownBy(() -> HeadersDeServico.validar(headers)).isInstanceOf(IllegalArgumentException.class)
			.hasMessage(mensagem);
	}

	// --- nome ---

	@Test
	void ca05_9_nome_invalido_cita_o_nome_em_repr_e_a_lista_de_caracteres() {
		recusa(h("bad name", "v"), "Nome de header inválido: 'bad name'. Use só letras, dígitos e !#$%&'*+-.^_`|~");
		recusa(h("", "v"), "Nome de header inválido: ''. Use só letras, dígitos e !#$%&'*+-.^_`|~");
		recusa(h("João", "v"), "Nome de header inválido: 'João'. Use só letras, dígitos e !#$%&'*+-.^_`|~");
		recusa(h("X-A\n", "v"), "Nome de header inválido: 'X-A\\n'. Use só letras, dígitos e !#$%&'*+-.^_`|~");
		// "it's" é tchar válido na regex do Python (rotas.py:1198): aceito, como lá (confirmado na paridade, 201)
		assertThat(HeadersDeServico.validar(h("it's", "v"))).containsEntry("it's", "v");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", " X-A", "X-A ", "X-A\n", "X-A\r\n", "X:A", "X-A:", "João", "X-🚀", "X\u0000A",
			"X\tA", "(X)", "X/A", "X@A", "X,A", "X;A", "X=A", "\"X\"", "X[A]", "X{A}", "X\\A", "X?A", "ＡＢ", "X-٣" })
	void ca05_9_nome_fora_dos_tchar_da_rfc_7230_e_recusado(String nome) {
		assertThatThrownBy(() -> HeadersDeServico.validar(h(nome, "v"))).isInstanceOf(IllegalArgumentException.class)
			.hasMessageStartingWith("Nome de header inválido: ");
	}

	@Test
	void ca05_9_nome_com_todos_os_tchar_e_valor_com_tab_no_meio_passam() {
		var entrada = h("X!#$%&'*+-.^_`|~0aZ", "a\tb", "Authorization", "Bearer abc.def-ghi_=", "X-Vazio", "");
		assertThat(HeadersDeServico.validar(entrada)).containsExactlyEntriesOf(entrada);
	}

	// --- controlados pelo cliente ---

	@ParameterizedTest
	@ValueSource(strings = { "Host", "host", "HOST", "Content-Length", "content-length", "Transfer-Encoding", "Connection",
			"Keep-Alive", "Upgrade", "TE", "Trailer", "Proxy-Connection" })
	void ca05_9_cabecalho_controlado_pelo_cliente_http_e_recusado_sem_diferenciar_caixa(String nome) {
		recusa(h(nome, "x"), "O header '" + nome + "' é controlado pelo cliente HTTP e não pode ser definido");
	}

	@Test
	void ca05_9_nome_invalido_vem_antes_do_controlado() {
		recusa(h("Host ", "x"), "Nome de header inválido: 'Host '. Use só letras, dígitos e !#$%&'*+-.^_`|~");
	}

	// --- duplicado ---

	@Test
	void ca05_9_duplicado_sem_diferenciar_caixa_cita_o_segundo_nome() {
		recusa(h("X-Token", "a", "x-token", "b"),
				"O header 'x-token' aparece mais de uma vez (maiúsculas e minúsculas não diferenciam)");
		recusa(h("X-A", "1", "X-B", "2", "x-a", "3"),
				"O header 'x-a' aparece mais de uma vez (maiúsculas e minúsculas não diferenciam)");
	}

	@Test
	void ca05_9_primeiro_erro_na_ordem_dos_cabecalhos() {
		recusa(h("X-A", "ok", "bad name", "v", "Host", "x"), "Nome de header inválido: 'bad name'. Use só letras, dígitos e !#$%&'*+-.^_`|~");
		recusa(h("X-A", "café", "Host", "x"), "O valor do header 'X-A' " + ASCII);
	}

	// --- valor ---

	@ParameterizedTest
	@ValueSource(strings = { " ", "   ", "\t", " \t ", "\t\t" })
	void ca05_9_valor_so_com_espacos_e_tabs_e_recusado(String valor) {
		recusa(h("X-A", valor), "O valor do header 'X-A' só tem espaços");
	}

	@Test
	void ca05_9_valor_vazio_e_aceito_e_continua_vazio() {
		assertThat(HeadersDeServico.validar(h("X-Vazio", ""))).containsExactly(Map.entry("X-Vazio", ""));
	}

	@ParameterizedTest
	@ValueSource(strings = { "João", "🚀", "​", " ", "\u0085", "a b", "ção", "é\u0000" })
	void ca05_9_valor_nao_ascii_e_recusado_antes_do_controle(String valor) {
		recusa(h("X-A", valor), "O valor do header 'X-A' " + ASCII);
	}

	@ParameterizedTest
	@ValueSource(strings = { "a\r\nX-Evil: 1", "a\nb", "a\rb", "\u0000", "a\u0000", "\u007f", "a\u001bb", "\u000b", "\u000c",
			"\u001f", "a\u0001" })
	void ca05_9_valor_com_caractere_de_controle_e_recusado(String valor) {
		recusa(h("X-A", valor), "O valor do header 'X-A' " + CONTROLE);
	}

	@Test
	void ca05_9_o_valor_perde_so_os_espacos_e_tabs_das_pontas() {
		var saida = HeadersDeServico.validar(h("Authorization", "  Bearer abc  ", "X-T", "\tabc\t", "X-M", " a b "));
		assertThat(saida).containsExactly(Map.entry("Authorization", "Bearer abc"), Map.entry("X-T", "abc"),
				Map.entry("X-M", "a b"));
	}

	@Test
	void ca05_9_o_controle_depois_do_strip_e_o_que_conta() {
		// o tab no fim sai no strip; o tab no meio fica; uma quebra de linha no meio recusa
		assertThat(HeadersDeServico.validar(h("X-A", "a\tb\t"))).containsExactly(Map.entry("X-A", "a\tb"));
		recusa(h("X-A", "a\tb\nc"), "O valor do header 'X-A' " + CONTROLE);
	}

	@Test
	void ca05_9_a_ordem_de_entrada_e_a_ordem_de_saida_e_a_entrada_nao_e_alterada() {
		var entrada = h("Zeta", " 1 ", "Alfa", "2", "Meio", "3");
		var saida = HeadersDeServico.validar(entrada);
		assertThat(List.copyOf(saida.keySet())).containsExactly("Zeta", "Alfa", "Meio");
		assertThat(entrada.get("Zeta")).isEqualTo(" 1 ");
	}

	@Test
	void ca05_9_mapa_vazio_e_valido() {
		assertThat(HeadersDeServico.validar(h())).isEmpty();
	}

	static Stream<String> valoresEnormes() {
		return Stream.of("a".repeat(100_000));
	}

	@ParameterizedTest
	@MethodSource("valoresEnormes")
	void ca05_9_valor_enorme_ascii_passa(String valor) {
		assertThat(HeadersDeServico.validar(h("X-A", valor))).containsEntry("X-A", valor);
	}
}
