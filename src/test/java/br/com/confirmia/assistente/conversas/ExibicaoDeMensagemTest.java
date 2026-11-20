package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * D4 da spec 06 e CA06.10: {@code ExibicaoDeMensagem} é o porte integral de {@code agentes.para_exibicao},
 * {@code desescapar_digitado} e {@code _texto_dos_blocos} ({@code agentes.py:844-1015}): tira o carimbo, o cabeçalho de
 * grupo (vira {@code autor}) e o marcador (vira {@code tipo}), desfaz o escape do digitado e o recuo de grupo; os blocos
 * JSON do histórico antigo só valem se o conteúdo for byte a byte igual ao {@code json.dumps} do Python, com e sem
 * {@code ensure_ascii}. Todos os valores esperados foram conferidos rodando o Python 3.13 do {@code .venv}
 * ({@code agentes.para_exibicao}, {@code desescapar_digitado} e {@code _texto_dos_blocos}).
 *
 * <p>
 * Interface esperada ({@code conversas/ExibicaoDeMensagem}, final, estática):
 * {@code Exibicao paraExibicao(String conteudo, String papel, boolean grupo, boolean migrada)} com
 * {@code record Exibicao(String tipo, String autor, String texto)};
 * {@code String desescaparDigitado(String texto, boolean primeira)};
 * {@code Optional<Blocos> textoDosBlocos(String conteudo)} com {@code record Blocos(String texto, boolean temImagem)};
 * {@code boolean comecaPorMarcador(String texto)}.
 */
class ExibicaoDeMensagemTest {

	private static final String B = "\\";
	private static final String C = "[segunda-feira, 02/10/2026 10:00]";
	private static final String PROFUNDO = "[{\"type\":\"text\",\"text\":" + "[".repeat(100_000) + "]".repeat(100_000) + "}]";

	private static Arguments caso(String conteudo, String papel, boolean grupo, boolean migrada, String tipo, String autor,
			String texto) {
		return Arguments.of(conteudo, papel, grupo, migrada, tipo, autor, texto);
	}

	private static String blocoTexto(String escapado) {
		return "[{\"type\": \"text\", \"text\": \"" + escapado + "\"}]";
	}

	static Stream<Arguments> paraExibicao() {
		return Stream.of(
				// carimbo, marcadores e escape (papel user)
				caso(C + " oi", "user", false, true, "texto", null, "oi"),
				caso(C + " [imagem] um gato", "user", false, true, "imagem", null, "um gato"),
				caso(C + " [imagem]", "user", false, true, "imagem", null, ""),
				caso(C + " [áudio] me lembra", "user", false, true, "audio", null, "me lembra"),
				caso(C + " [imagem]x", "user", false, true, "texto", null, "[imagem]x"),
				caso(C + " " + B + "[áudio] x", "user", false, true, "texto", null, "[áudio] x"),
				caso(C + " [áudio] " + B + "[x", "user", false, true, "audio", null, B + "[x"),
				caso(C + " [áudio] a\n" + B + "[b", "user", false, true, "audio", null, "a\n[b"),
				caso(C + " " + B + "oi", "user", false, true, "texto", null, B + "oi"),
				caso(C + " " + B + B + "[x", "user", false, true, "texto", null, B + "[x"),
				caso(C + " " + B + " [x", "user", false, true, "texto", null, " [x"),
				caso(C + " ＼[x", "user", false, true, "texto", null, "＼[x"),
				caso(C + " " + B + "（x", "user", false, true, "texto", null, "（x"),
				caso(C + " oi\n" + B + "[áudio] x\n" + B + "oi", "user", false, true, "texto", null,
						"oi\n[áudio] x\n" + B + "oi"),
				caso(C + " ​" + B + "[x", "user", false, true, "texto", null, "​[x"),
				caso(C + " " + B + "​[x", "user", false, true, "texto", null, "​[x"),
				caso(C + " [terça-feira, 03/10/2026 09:00] " + B + "[x", "user", false, true, "texto", null,
						"[terça-feira, 03/10/2026 09:00] [x"),
				caso(C + " [imagem]\nlegenda", "user", false, true, "imagem", null, "\nlegenda"),
				caso(C + " [imagem]\r\nx", "user", false, true, "texto", null, "[imagem]\r\nx"),
				caso(C + " [mídia] doc", "user", false, true, "midia", null, "doc"),
				caso(C + " [mídia]", "user", false, true, "midia", null, ""),
				caso(C + " [Mídia] x", "user", false, true, "texto", null, "[Mídia] x"),
				caso(C + " [imagem] " + B + "[x", "user", false, true, "imagem", null, B + "[x"),
				caso("[24/10/2026 10:00] [imagem] olha", "user", false, true, "imagem", null, "olha"),
				caso("[24/10/2026 10:00] " + B + "[imagem] olha", "user", false, true, "texto", null, "[imagem] olha"),
				caso("oi sem carimbo", "user", false, true, "texto", null, "oi sem carimbo"),
				caso("", "user", false, true, "texto", null, ""),
				// o carimbo sem dia da semana, colado, e só no começo
				caso("[x 02/10/2026 10:00]oi", "user", false, true, "texto", null, "oi"),
				caso("[x 02/10/2026 10:00]  oi", "user", false, true, "texto", null, " oi"),
				caso("[a]\n 02/10/2026 10:00] oi", "user", false, true, "texto", null, "[a]\n 02/10/2026 10:00] oi"),
				// o \d do Python é Unicode: dígitos arábicos casam
				caso("[sexta-feira, ٠٢/١٠/٢٠٢٦ ١٠:٠٠] oi", "user", false, true, "texto", null, "oi"),
				// cabeçalho de grupo e recuo
				caso(C + " (…1234) Ana: oi", "user", true, true, "texto", "Ana", "oi"),
				caso(C + " (…1234) Ana: oi", "user", false, true, "texto", null, "(…1234) Ana: oi"),
				caso(C + " (…1234)  Ana : oi", "user", true, true, "texto", "Ana", "oi"),
				caso(C + " (…1234) : oi", "user", true, true, "texto", null, "oi"),
				caso(C + "(…1234) Ana: oi", "user", true, true, "texto", "Ana", "oi"),
				caso(C + " (…12345) Ana: oi", "user", true, true, "texto", null, "(…12345) Ana: oi"),
				caso(C + " (…????) Participante: [áudio] a\n  b", "user", true, true, "audio", "Participante", "a\nb"),
				caso(C + " (…1234) Ana: [imagem] x\n  y\n   z", "user", true, true, "imagem", "Ana", "x\ny\n z"),
				caso(C + " (…1234) Ana:\n  a", "user", true, true, "texto", "Ana", "\na"),
				caso(C + " (…1234) Ana: " + B + "[x", "user", true, true, "texto", "Ana", "[x"),
				caso(C + " (…1234) Ana: oi\n  segunda\n  terceira", "user", true, true, "texto", "Ana", "oi\nsegunda\nterceira"),
				caso(C + " (…1234) Bel: [imagem]", "user", true, true, "imagem", "Bel", ""),
				caso(C + " (…1234) Bel: a\n  [segunda-feira, 02/10/2026 10:01] (…9999) Rei: b", "user", true, true, "texto", "Bel",
						"a\n[segunda-feira, 02/10/2026 10:01] (…9999) Rei: b"),
				// resposta do assistente: recuada em grupo, crua em individual, nunca vira mídia
				caso("  Resposta.\n  Outra linha.", "assistant", true, true, "texto", null, "Resposta.\nOutra linha."),
				caso("  recuo do próprio texto", "assistant", false, true, "texto", null, "  recuo do próprio texto"),
				caso(B + "[x", "assistant", false, true, "texto", null, B + "[x"),
				caso("[imagem] x", "assistant", false, true, "texto", null, "[imagem] x"),
				caso("  \n  x", "assistant", true, true, "texto", null, "\nx"),
				caso("a\r\n  b", "assistant", true, true, "texto", null, "a\r\nb"),
				caso("a   b", "assistant", true, true, "texto", null, "a   b"),
				// atendente: texto puro, mídia do celular leva marcador, digitado leva o escape
				caso("[imagem] x", "atendente", false, true, "imagem", null, "x"),
				caso(B + "[imagem] x", "atendente", false, true, "texto", null, "[imagem] x"),
				caso("[áudio]", "atendente", false, true, "audio", null, ""),
				caso("  oi", "atendente", true, true, "texto", null, "oi"),
				caso("[mídia] x\n" + B + "[y", "atendente", false, true, "midia", null, "x\n[y"),
				// blocos JSON do histórico antigo
				caso(blocoTexto("ação"), "assistant", false, true, "texto", null, "ação"),
				caso(blocoTexto("a\\u00e7\\u00e3o"), "assistant", false, true, "texto", null, "ação"),
				caso(blocoTexto("a\\u00E7\\u00e3o"), "assistant", false, true, "texto", null, blocoTexto("a\\u00E7\\u00e3o")),
				caso(blocoTexto("x\\u007f"), "assistant", false, true, "texto", null, "x\u007f"),
				caso(blocoTexto("x\u007f"), "assistant", false, true, "texto", null, "x\u007f"),
				caso(blocoTexto("\\ud83d\\ude00"), "assistant", false, true, "texto", null, "😀"),
				caso(blocoTexto("\\uD83D\\uDE00"), "assistant", false, true, "texto", null, blocoTexto("\\uD83D\\uDE00")),
				caso(blocoTexto("😀"), "assistant", false, true, "texto", null, "😀"),
				caso("[{\"type\":\"text\",\"text\":\"a\"}]", "assistant", false, true, "texto", null,
						"[{\"type\":\"text\",\"text\":\"a\"}]"),
				caso("[{\"type\": \"text\",\"text\": \"a\"}]", "assistant", false, true, "texto", null,
						"[{\"type\": \"text\",\"text\": \"a\"}]"),
				caso(blocoTexto("a") + " ", "assistant", false, true, "texto", null, blocoTexto("a") + " "),
				caso("[{\"type\": \"text\", \"text\": \"a\"}, {\"type\": \"text\", \"text\": \"b\"}]", "assistant", false, true,
						"texto", null, "a\nb"),
				caso(blocoTexto("a"), "assistant", false, false, "texto", null, blocoTexto("a")),
				caso(blocoTexto("a"), "atendente", false, true, "texto", null, "a"),
				caso(blocoTexto("a"), "user", false, false, "texto", null, "a"),
				caso("[{\"type\": \"image\", \"source\": {}}]", "user", false, true, "imagem", null, ""),
				caso("[{\"type\": \"image\", \"source\": {\"type\": \"base64\", \"data\": \"AAA\"}}, {\"type\": \"text\", \"text\": \"foto\"}]",
						"user", false, true, "imagem", null, "foto"),
				caso("[{\"type\": \"image\", \"source\": {}}, {\"type\": \"text\", \"text\": \"[terça-feira, 02/09/2025 11:15] olha\"}]",
						"user", false, true, "imagem", null, "olha"),
				caso("[{\"type\": \"tool_use\", \"id\": \"t1\", \"name\": \"x\", \"input\": {}}]", "assistant", false, true,
						"texto", null, ""),
				caso("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1.0}]", "assistant", false, true, "texto", null, "a"),
				caso("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1e2}]", "assistant", false, true, "texto", null,
						"[{\"type\": \"text\", \"text\": \"a\", \"n\": 1e2}]"),
				caso("[{\"type\": \"text\", \"text\": \"a\", \"n\": [{\"type\": \"text\"}]}]", "assistant", false, true,
						"texto", null, "a"),
				caso("[{\"type\": \"text\", \"type\": \"text\", \"text\": \"a\"}]", "assistant", false, true, "texto", null,
						"[{\"type\": \"text\", \"type\": \"text\", \"text\": \"a\"}]"),
				caso("[{\"text\": \"a\", \"type\": \"text\"}]", "assistant", false, true, "texto", null, "a"),
				caso(blocoTexto("a\\nb\\\"c\\\\d\\/e"), "assistant", false, true, "texto", null, blocoTexto("a\\nb\\\"c\\\\d\\/e")),
				caso(blocoTexto("a\\u0000b"), "assistant", false, true, "texto", null, "a\u0000b"),
				caso(blocoTexto("\\ud800"), "assistant", false, true, "texto", null, blocoTexto("\\ud800")),
				caso("[{\"type\": \"text\", \"text\": null}]", "assistant", false, true, "texto", null,
						"[{\"type\": \"text\", \"text\": null}]"),
				caso("[]", "assistant", false, true, "texto", null, "[]"),
				caso("[{\"type\": \"text\", \"text\": \"a\"}", "assistant", false, true, "texto", null,
						"[{\"type\": \"text\", \"text\": \"a\"}"),
				caso(blocoTexto("a") + " x", "assistant", false, true, "texto", null, blocoTexto("a") + " x"),
				caso(blocoTexto("a"), "assistant", true, true, "texto", null, "a"),
				caso(blocoTexto("  a\\n  b"), "assistant", true, true, "texto", null, "a\nb"),
				caso(blocoTexto(C + " [áudio] oi"), "user", false, true, "audio", null, "oi"),
				caso(blocoTexto(C + " [áudio] oi"), "assistant", false, true, "texto", null, C + " [áudio] oi"),
				caso(PROFUNDO, "assistant", false, true, "texto", null, PROFUNDO),
				caso(PROFUNDO, "user", false, true, "texto", null, PROFUNDO));
	}

	@ParameterizedTest(name = "{index}: {1} grupo={2} migrada={3}")
	@MethodSource("paraExibicao")
	void ca06_10_para_exibicao_como_o_python(String conteudo, String papel, boolean grupo, boolean migrada, String tipo,
			String autor, String texto) {
		var e = ExibicaoDeMensagem.paraExibicao(conteudo, papel, grupo, migrada);
		assertThat(e.tipo()).as("tipo").isEqualTo(tipo);
		assertThat(e.autor()).as("autor").isEqualTo(autor);
		assertThat(e.texto()).as("texto").isEqualTo(texto);
		// port: test_para_exibicao, test_so_marcador_ou_vazio, test_para_exibicao_casos, test_para_exibicao_nao_explode_com_blocos_ruins
	}

	@Test
	void ca06_10_so_o_carimbo_e_so_o_carimbo_com_espaco_viram_texto_vazio() {
		assertThat(ExibicaoDeMensagem.paraExibicao(C, "user", false, true).texto()).isEmpty();
		assertThat(ExibicaoDeMensagem.paraExibicao(C + " ", "user", false, true).texto()).isEmpty();
		assertThat(ExibicaoDeMensagem.paraExibicao(C + " [áudio]", "user", false, true).tipo()).isEqualTo("audio");
	}

	// --- desescapar_digitado ---

	static Stream<Arguments> desescapar() {
		return Stream.of(Arguments.of(B + "【x", true, "【x"), Arguments.of(B + "⑴ x", true, "⑴ x"),
				Arguments.of(B + "⁽x", true, "⁽x"), Arguments.of(B + "﹙x", true, "﹙x"), Arguments.of(B + "〔x", true, "〔x"),
				Arguments.of(B + "<x", true, B + "<x"), Arguments.of(B + "{x", true, "{x"),
				Arguments.of(B + "«x", true, B + "«x"), Arguments.of(B + "́[x", true, "́[x"),
				Arguments.of(B + " 　[x", true, " 　[x"), Arguments.of(B + "(x", true, "(x"),
				Arguments.of(B + "[", true, "["), Arguments.of(B, true, B), Arguments.of(B + B, true, B),
				Arguments.of(B + B + B + "[", true, B + B + "["), Arguments.of("\n" + B + "[x", true, "\n[x"),
				Arguments.of("a\n" + B + "[x", false, "a\n[x"), Arguments.of("a\r\n" + B + "[x", true, "a\r\n[x"),
				Arguments.of("a " + B + "[x", true, "a [x"), Arguments.of("a\u0085" + B + "[x", true, "a\u0085[x"),
				Arguments.of("a\u001c" + B + "[x", true, "a\u001c[x"), Arguments.of("​" + B + "[x", true, "​[x"),
				Arguments.of(B + "ㅤ[x", true, "ㅤ[x"), Arguments.of(B + "⠀[x", true, "⠀[x"),
				Arguments.of(B + "ᅟ[x", true, "ᅟ[x"),
				Arguments.of(C + " " + B + "[x", true, C + " [x"),
				Arguments.of(C + "(…1234) Ana: " + B + "[x", true, C + "(…1234) Ana: [x"),
				Arguments.of("[segunda-feira, 32/10/2026 10:00] " + B + "[x", true,
						"[segunda-feira, 32/10/2026 10:00] " + B + "[x"),
				Arguments.of(C + B + "[x", true, C + "[x"), Arguments.of("　" + B + "[x", true, "　[x"),
				Arguments.of("x" + B + "[y", true, "x" + B + "[y"), Arguments.of("  " + B + "[x", true, "  [x"),
				Arguments.of(B + B + "x", true, B + "x"), Arguments.of(B + B + "[x", true, B + "[x"),
				Arguments.of("＼＼[x", true, "＼＼[x"), Arguments.of(B + "＼[x", true, "＼[x"),
				Arguments.of("＼[x", true, "＼[x"),
				Arguments.of("[quarta-feira, 30/09/2026 10:00] " + C + " " + B + "[x", true,
						"[quarta-feira, 30/09/2026 10:00] " + C + " [x"),
				Arguments.of("[quarta-feira, 30/09/2026 10:00]" + B + "[x", true, "[quarta-feira, 30/09/2026 10:00][x"),
				Arguments.of("[a 02/10/2026 10:00] " + B + "[x", true, "[a 02/10/2026 10:00] " + B + "[x"));
	}

	@ParameterizedTest(name = "{index}: primeira={1}")
	@MethodSource("desescapar")
	void ca06_10_desescapar_digitado_como_o_python(String texto, boolean primeira, String esperado) {
		assertThat(ExibicaoDeMensagem.desescaparDigitado(texto, primeira)).isEqualTo(esperado);
	}

	@Test
	void ca06_10_primeira_false_nao_mexe_na_primeira_linha_mas_mexe_nas_outras() {
		assertThat(ExibicaoDeMensagem.desescaparDigitado(B + "[a\n" + B + "[b", false)).isEqualTo(B + "[a\n[b");
		assertThat(ExibicaoDeMensagem.desescaparDigitado(B + "[a\n" + B + "[b", true)).isEqualTo("[a\n[b");
	}

	@Test
	void ca06_10_texto_enorme_de_barras_e_linhas_nao_estoura_a_pilha_nem_demora() {
		String texto = ("​".repeat(2000) + "[" + "a".repeat(5000) + " 01/01/2020\n" + B.repeat(30000) + "[\n").repeat(10);
		long inicio = System.nanoTime();
		ExibicaoDeMensagem.desescaparDigitado(texto, true);
		ExibicaoDeMensagem.paraExibicao(C + " " + texto, "user", true, true);
		assertThat((System.nanoTime() - inicio) / 1_000_000_000.0).isLessThan(10.0);
	}

	// --- _texto_dos_blocos ---

	static Stream<Arguments> blocos() {
		return Stream.of(Arguments.of(blocoTexto("a"), "a", false), Arguments.of("[{\"type\": \"text\", \"text\": \"a\"}, 1]", null, false),
				Arguments.of("[{\"type\": \"image\", \"source\": 1}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": 1}]", null, false),
				Arguments.of("[{\"type\": \"image\", \"source\": {}}]", "", true),
				// NaN e Infinity dentro do bloco: o json.loads do Python os lê e o json.dumps os escreve igual
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": NaN}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": Infinity}]", "a", false),
				// números: só valem se o repr do Python escreve o mesmo texto
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1E5}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 100000.0}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1e+16}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1e-05}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 12345678901234567890}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": -0}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": -0.0}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 0.10}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1.0E-5}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": true}]", "a", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"n\": null}]", "a", false),
				// texto: escapes e caracteres
				Arguments.of(blocoTexto("\\u00e9"), "é", false), Arguments.of(blocoTexto("é"), "é", false),
				Arguments.of(blocoTexto("\\n"), "\n", false), Arguments.of(blocoTexto("\\t\\b\\f\\r"), "\t\b\f\r", false),
				Arguments.of(blocoTexto("\\u001f"), "\u001f", false), Arguments.of(blocoTexto("\\u2028"), " ", false),
				Arguments.of(blocoTexto(" "), " ", false), Arguments.of(blocoTexto("\u0085"), "\u0085", false),
				Arguments.of(blocoTexto("\\u0085"), "\u0085", false), Arguments.of(blocoTexto("\\ud83d"), null, false),
				Arguments.of(blocoTexto("\\ude00\\ud83d"), null, false),
				// espaçamento do json.dumps
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\"},{\"type\": \"text\", \"text\": \"b\"}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\"} , {\"type\": \"text\", \"text\": \"b\"}]", null, false),
				Arguments.of("[ {\"type\": \"text\", \"text\": \"a\"}]", null, false),
				Arguments.of(blocoTexto("a") + "\n", null, false),
				Arguments.of("[{\"type\":\"text\", \"text\": \"a\"}]", null, false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\"}, {\"type\": \"image\", \"source\": {\"type\": \"url\", \"url\": \"x\"}}]",
						"a", true),
				Arguments.of(blocoTexto(""), "", false),
				Arguments.of("[{\"type\": \"image\", \"source\": {}}, {\"type\": \"image\", \"source\": {}}]", "", true),
				Arguments.of("[{\"type\": \"tool_result\", \"tool_use_id\": \"t\", \"content\": \"x\"}]", "", false),
				Arguments.of("[{\"type\": \"text\", \"text\": \"a\", \"cache_control\": {\"type\": \"ephemeral\"}}]", "a", false));
	}

	@ParameterizedTest(name = "{index}")
	@MethodSource("blocos")
	void ca06_11_texto_dos_blocos_so_vale_byte_a_byte_igual_ao_json_dumps(String conteudo, String texto, boolean imagem) {
		var r = ExibicaoDeMensagem.textoDosBlocos(conteudo);
		if (texto == null) {
			assertThat(r).isEmpty();
		}
		else {
			assertThat(r).isPresent();
			assertThat(r.get().texto()).isEqualTo(texto);
			assertThat(r.get().temImagem()).isEqualTo(imagem);
		}
	}

	@Test
	void ca06_11_o_que_nao_comeca_por_colchete_e_chave_nunca_e_bloco() {
		for (String c : new String[] { "", "[", "{", "oi", "[1]", "[\"x\"]", " [{\"type\": \"text\", \"text\": \"a\"}]" }) {
			assertThat(ExibicaoDeMensagem.textoDosBlocos(c)).as(c).isEmpty();
		}
	}

	@Test
	void ca06_11_json_profundo_demais_nao_estoura_a_pilha_e_nao_e_bloco() {
		assertThat(ExibicaoDeMensagem.textoDosBlocos(PROFUNDO)).isEmpty();
		assertThat(ExibicaoDeMensagem.textoDosBlocos("[{\"type\":\"text\",\"text\":\"a\",\"n\":" + "[".repeat(50_000) + "]".repeat(50_000) + "}]"))
			.isEmpty();
	}

	@Test
	void ca06_11_numero_enorme_que_vira_infinito_nao_e_bloco_porque_o_dumps_escreve_infinity() {
		assertThat(ExibicaoDeMensagem.textoDosBlocos("[{\"type\":\"text\",\"text\":\"a\",\"n\":1e999999}]")).isEmpty();
		assertThat(ExibicaoDeMensagem.textoDosBlocos("[{\"type\": \"text\", \"text\": \"a\", \"n\": 1e999999}]")).isEmpty();
	}

	// --- marcadores ---

	@Test
	void ca06_10_comeca_por_marcador_so_com_fim_espaco_ou_quebra_depois() {
		for (String c : new String[] { "[imagem]", "[imagem] x", "[imagem]\nx", "[áudio]", "[áudio] x", "[mídia]", "[mídia]\nx" }) {
			assertThat(ExibicaoDeMensagem.comecaPorMarcador(c)).as(c).isTrue();
		}
		for (String c : new String[] { "[imagem]x", "[Imagem]", "[imagem]\r\nx", "[audio]", " [imagem]", "imagem", "", "[imagem]\tx" }) {
			assertThat(ExibicaoDeMensagem.comecaPorMarcador(c)).as(c).isFalse();
		}
	}
}
