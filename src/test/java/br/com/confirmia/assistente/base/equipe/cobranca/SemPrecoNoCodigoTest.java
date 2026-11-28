package br.com.confirmia.assistente.base.equipe.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Spec A, D15, CAA.29: nenhum preço no código. Os valores vêm da própria semente da V29 (o teste não crava os números) e não podem aparecer em {@code src/main/java} nem em
 * {@code src/main/resources} fora de {@code db/migration}, em nenhuma forma (centavos, {@code 297.00}, {@code 297,00}, {@code 2.673}); e nenhuma propriedade {@code assistente.*preco*}
 * existe. (A mudança de preço por SQL aparece nas rotas sem reiniciar: {@code PrecosDosPlanosTest}.)
 */
class SemPrecoNoCodigoTest {

	private static final Path SEMENTE = Path.of("src/main/resources/db/migration/V29__cobranca_asaas.sql");

	/** Os valores da semente em centavos, lidos do {@code VALUES} da migração. */
	private static Set<Long> valoresDaSemente() throws IOException {
		String sql = Files.readString(SEMENTE, StandardCharsets.UTF_8);
		int inicio = sql.indexOf("JOIN (VALUES");
		assertThat(inicio).as("a semente de preços está na V29").isPositive();
		String trecho = sql.substring(inicio, sql.indexOf("AS v (codigo", inicio));
		var valores = new LinkedHashSet<Long>();
		var m = Pattern.compile("(\\d{4,})::bigint").matcher(trecho);
		while (m.find()) {
			valores.add(Long.parseLong(m.group(1)));
		}
		return valores;
	}

	private static List<String> formas(long centavos) {
		String reais = String.valueOf(centavos / 100);
		String agrupado = reais.length() > 3 ? reais.substring(0, reais.length() - 3) + "." + reais.substring(reais.length() - 3) : reais;
		return List.of(String.valueOf(centavos), centavos / 100 + "." + String.format("%02d", centavos % 100),
				centavos / 100 + "," + String.format("%02d", centavos % 100),
				agrupado + "," + String.format("%02d", centavos % 100),
				centavos % 100 == 0 && centavos / 100 >= 1000 ? agrupado : agrupado + "," + String.format("%02d", centavos % 100),
				centavos % 100 == 0 && centavos / 100 >= 1000 ? reais : reais + "," + String.format("%02d", centavos % 100));
	}

	@Test
	void caa29_a_semente_tem_quatro_valores() throws IOException {
		assertThat(valoresDaSemente()).hasSize(4);
	}

	@Test
	void caa29_nenhum_valor_da_semente_aparece_no_fonte_de_producao() throws IOException {
		var achados = new ArrayList<String>();
		var padroes = new ArrayList<Pattern>();
		for (long v : valoresDaSemente()) {
			for (String forma : formas(v)) {
				padroes.add(Pattern.compile("(?<![\\w.])" + Pattern.quote(forma) + "(?![\\w])"));
			}
		}
		for (Path raiz : List.of(Path.of("src/main/java"), Path.of("src/main/resources"))) {
			try (Stream<Path> arquivos = Files.walk(raiz)) {
				for (Path arquivo : arquivos.filter(Files::isRegularFile).filter(a -> !a.toString().replace('\\', '/').contains("db/migration")).toList()) {
					String nome = arquivo.getFileName().toString();
					if (!(nome.endsWith(".java") || nome.endsWith(".properties") || nome.endsWith(".yml") || nome.endsWith(".json") || nome.endsWith(".sql"))) {
						continue;
					}
					List<String> linhas = Files.readAllLines(arquivo, StandardCharsets.UTF_8);
					for (int i = 0; i < linhas.size(); i++) {
						String linha = linhas.get(i);
						if (linha.strip().startsWith("*") || linha.strip().startsWith("/*") || linha.strip().startsWith("//")
								|| linha.strip().startsWith("#")) {
							continue;
						}
						for (Pattern p : padroes) {
							if (p.matcher(linha).find()) {
								achados.add(arquivo + ":" + (i + 1) + " " + p.pattern());
							}
						}
					}
				}
			}
		}
		assertThat(achados).as("preço no código").isEmpty();
	}

	@Test
	void caa29_nenhuma_propriedade_de_preco_existe() throws IOException {
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/resources"))) {
			for (Path arquivo : arquivos.filter(a -> a.getFileName().toString().startsWith("application")).toList()) {
				assertThat(Files.readString(arquivo, StandardCharsets.UTF_8)).as(arquivo.toString())
						.doesNotContainPattern("(?m)^\\s*assistente\\.[\\w.-]*preco[\\w.-]*\\s*[=:]");
			}
		}
		try (Stream<Path> fontes = Files.walk(Path.of("src/main/java"))) {
			for (Path fonte : fontes.filter(a -> a.toString().endsWith(".java")).toList()) {
				assertThat(Files.readString(fonte, StandardCharsets.UTF_8)).as(fonte.toString()).doesNotContainPattern("\\$\\{assistente\\.[\\w.-]*preco");
			}
		}
	}
}
