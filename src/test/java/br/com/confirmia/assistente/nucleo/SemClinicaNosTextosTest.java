package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Spec N, CAN.2 e CAN.5: os textos do back que chegam à tela ou ao e-mail não dizem "clínica" (o termo genérico é
 * "negócio"). Varre as aspas dos fontes em {@code src/main/java}, menos comentários; nomes de código ({@code nome_da_clinica},
 * {@code NOME_DA_CLINICA}) e as chaves JSON em minúscula e sem acento não contam. Exceções por spec: os modelos de nicho
 * e os termos (src/main/resources/nichos e termos) não são varridos; os termos mudam só com versão nova.
 */
class SemClinicaNosTextosTest {

	private static final Pattern PROSA = Pattern.compile("\"[^\"\\n]*((?i:clínicas?)|\\bClinicas?\\b|@\\S*clinica)[^\"\\n]*\"");
	private static final Pattern IDENTIFICADOR = Pattern.compile("\"[a-z_.]*clinica[a-z_]*\"");

	/** O que sobra da linha sem comentário; vazio se ela é só comentário. */
	static String semComentario(String linha) {
		String t = linha.strip();
		if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) {
			return "";
		}
		return linha.replaceAll("\\s//\\s.*$", "");
	}

	static List<String> violacoes(String nome, String fonte) {
		var achados = new java.util.ArrayList<String>();
		String[] linhas = fonte.split("\\R");
		for (int i = 0; i < linhas.length; i++) {
			String l = semComentario(linhas[i]);
			var m = PROSA.matcher(l);
			while (m.find()) {
				if (!IDENTIFICADOR.matcher(m.group()).matches()) {
					achados.add(nome + ":" + (i + 1) + ": " + linhas[i].strip());
					break;
				}
			}
		}
		return achados;
	}

	@Test
	void CAN2_nenhum_texto_do_back_diz_clinica() throws IOException {
		var achados = new java.util.ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path p : arquivos.filter(f -> f.toString().endsWith(".java")).toList()) {
				achados.addAll(violacoes(p.toString().replace('\\', '/'), Files.readString(p)));
			}
		}
		assertThat(achados).isEmpty();
	}

	@Test
	void CAN5_o_detector_pega_texto_e_ignora_comentario_e_identificador() {
		assertThat(violacoes("A.java", "String t = \"Equipe da clínica\";")).hasSize(1);
		assertThat(violacoes("A.java", "orElse(\"sua clínica\")")).hasSize(1);
		assertThat(violacoes("A.java", "String t = \"Clinica Alfa\";")).hasSize(1);
		assertThat(violacoes("A.java", "// a dona da clínica \"lê\"")).isEmpty();
		assertThat(violacoes("A.java", " * a clínica \"informou\"")).isEmpty();
		assertThat(violacoes("A.java", "String k = \"nome_da_clinica\";")).isEmpty();
		assertThat(violacoes("A.java", "saida.put(\"clinica\", x);")).isEmpty();
	}
}
