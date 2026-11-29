package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Spec N, CAN.2 e CAN.5: os textos do back que chegam à tela ou ao e-mail não dizem "clínica" (o termo genérico é
 * "negócio"). Varre os literais de texto (aspas e text blocks {@code """}) dos fontes de {@code src/main/java}, sem
 * comentários. Qualquer grafia (clínica, Clinica, CLINICA) em texto é violação; identificador não é, e a regra é de
 * identificador, não de caixa: a palavra colada em outras (nome_da_clinica, equipe_da_clinica) ou o literal exato
 * {@code "clinica"} (chave JSON da ficha, D3). Os modelos de nicho e os termos (src/main/resources) não são varridos.
 */
class SemClinicaNosTextosTest {

	private static final Pattern GRAFIA = Pattern.compile("cl[ií]nicas?", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Pattern EMAIL = Pattern.compile("@[\\w.-]*clinica", Pattern.CASE_INSENSITIVE);
	/** Literais exatos que são chave de contrato, não texto. */
	private static final Set<String> CHAVES = Set.of("clinica");

	private record Literal(String conteudo, int linha) {
	}

	/** Os literais de texto do fonte, ignorando comentários e literais de caractere. */
	static List<Literal> literais(String f) {
		var saida = new ArrayList<Literal>();
		int linha = 1;
		int i = 0;
		int n = f.length();
		while (i < n) {
			char c = f.charAt(i);
			if (c == '\n') {
				linha++;
				i++;
			}
			else if (f.startsWith("//", i)) {
				while (i < n && f.charAt(i) != '\n') {
					i++;
				}
			}
			else if (f.startsWith("/*", i)) {
				int fim = f.indexOf("*/", i + 2);
				fim = fim < 0 ? n : fim + 2;
				linha += (int) f.substring(i, fim).chars().filter(x -> x == '\n').count();
				i = fim;
			}
			else if (f.startsWith("\"\"\"", i)) {
				int fim = i + 3;
				while (fim < n && !(f.startsWith("\"\"\"", fim) && f.charAt(fim - 1) != '\\')) {
					fim++;
				}
				String conteudo = f.substring(i + 3, Math.min(fim, n));
				saida.add(new Literal(conteudo, linha));
				linha += (int) conteudo.chars().filter(x -> x == '\n').count();
				i = Math.min(fim + 3, n);
			}
			else if (c == '"') {
				int fim = i + 1;
				while (fim < n && f.charAt(fim) != '"' && f.charAt(fim) != '\n') {
					fim += f.charAt(fim) == '\\' ? 2 : 1;
				}
				saida.add(new Literal(f.substring(i + 1, Math.min(fim, n)), linha));
				i = Math.min(fim + 1, n);
			}
			else if (c == '\'') {
				int fim = i + 1;
				while (fim < n && f.charAt(fim) != '\'' && f.charAt(fim) != '\n') {
					fim += f.charAt(fim) == '\\' ? 2 : 1;
				}
				i = Math.min(fim + 1, n);
			}
			else {
				i++;
			}
		}
		return saida;
	}

	static boolean ehViolacao(String texto) {
		if (CHAVES.contains(texto)) {
			return false;
		}
		if (EMAIL.matcher(texto).find()) {
			return true;
		}
		var m = GRAFIA.matcher(texto);
		while (m.find()) {
			boolean acentuada = m.group().toLowerCase().contains("í");
			boolean colada = (m.start() > 0 && identificador(texto.charAt(m.start() - 1)))
					|| (m.end() < texto.length() && identificador(texto.charAt(m.end())));
			if (acentuada || !colada) {
				return true;
			}
		}
		return false;
	}

	private static boolean identificador(char c) {
		return Character.isLetterOrDigit(c) || c == '_' || c == '-';
	}

	static List<String> violacoes(String nome, String fonte) {
		var achados = new ArrayList<String>();
		for (Literal l : literais(fonte)) {
			if (ehViolacao(l.conteudo())) {
				achados.add(nome + ":" + l.linha() + ": " + l.conteudo().strip().replaceAll("\\s+", " "));
			}
		}
		return achados;
	}

	@Test
	void CAN2_nenhum_texto_do_back_diz_clinica() throws IOException {
		var achados = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path p : arquivos.filter(f -> f.toString().endsWith(".java")).toList()) {
				achados.addAll(violacoes(p.toString().replace('\\', '/'), Files.readString(p)));
			}
		}
		assertThat(achados).isEmpty();
	}

	@Test
	void CAN5_o_detector_pega_qualquer_grafia_em_texto() {
		assertThat(violacoes("A.java", "String t = \"Equipe da clínica\";")).hasSize(1);
		assertThat(violacoes("A.java", "orElse(\"sua clínica\")")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"Clinica Alfa\";")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"sua clinica\";")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"CLINICA\";")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"CLÍNICA\";")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"nome@clinica.com.br\";")).hasSize(1);
	}

	@Test
	void CAN5_o_detector_cobre_text_block_com_a_linha_certa() {
		String fonte = "class A {\n  String t = \"\"\"\n    Olá,\n    a clínica enviou.\n    \"\"\";\n}\n";
		assertThat(violacoes("A.java", fonte)).hasSize(1).first().asString().startsWith("A.java:2:");
		assertThat(violacoes("A.java", "String t = \"\"\"\n  CLINICA X\n  \"\"\";")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"\"\"\n  nome_da_clinica\n  \"\"\";")).isEmpty();
	}

	@Test
	void CAN5_o_detector_ignora_comentario_identificador_e_chave() {
		assertThat(violacoes("A.java", "// a dona da clínica \"lê\"\nint x;")).isEmpty();
		assertThat(violacoes("A.java", "/** a clínica\n * \"informou\" */\nint x;")).isEmpty();
		assertThat(violacoes("A.java", "String k = \"nome_da_clinica\";")).isEmpty();
		assertThat(violacoes("A.java", "String s = \"SELECT equipe.nomear_cliente_da_clinica(?, ?)\";")).isEmpty();
		assertThat(violacoes("A.java", "saida.put(\"clinica\", x);")).isEmpty();
		assertThat(violacoes("A.java", "String clinica = nome;")).isEmpty();
	}
}
