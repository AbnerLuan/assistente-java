package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Spec 29: os subpacotes do atendimento. Um subpacote não usa outro (CA29.1), controller sem JdbcClient (CA29.4), um só mapper
 * genérico de linha e nenhum {@code SELECT *} alimentando resposta do painel (CA29.3 e CA29.4), e o trabalhador do envio em massa sem
 * SQL nem {@code Map<String, Object>} de linha (CA29.5).
 */
class Spec29SubpacotesTest {

	private static final String RAIZ = "br.com.confirmia.assistente.atendimento";
	private static final List<String> SUBPACOTES = List.of("assistente", "envios", "indicadores", "painel", "sugestoes");
	private static final Path FONTES = Path.of("src/main/java/br/com/confirmia/assistente/atendimento");

	private static JavaClasses classes() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages(RAIZ);
	}

	@Test
	void ca29_1_nenhum_subpacote_do_atendimento_usa_outro() {
		JavaClasses classes = classes();
		for (String de : SUBPACOTES) {
			for (String para : SUBPACOTES) {
				if (!de.equals(para)) {
					noClasses().that().resideInAPackage(RAIZ + "." + de + "..").should().dependOnClassesThat()
							.resideInAPackage(RAIZ + "." + para + "..").because(de + " não pode usar " + para).check(classes);
				}
			}
		}
	}

	@Test
	void ca29_4_controller_do_atendimento_nao_depende_de_jdbc_client() {
		noClasses().that().resideInAPackage(RAIZ + "..").and().areAnnotatedWith(RestController.class).or()
				.areAnnotatedWith(Controller.class).should().dependOnClassesThat().areAssignableTo(JdbcClient.class)
				.allowEmptyShould(true).check(classes());
	}

	@Test
	void ca29_4_o_mapper_generico_de_linha_existe_numa_so_classe() throws IOException {
		try (Stream<Path> arquivos = Files.walk(FONTES)) {
			List<String> comRotulo = arquivos.filter(a -> a.toString().endsWith(".java")).filter(a -> leia(a).contains("getColumnLabel"))
					.map(a -> a.getFileName().toString()).toList();
			assertThat(comRotulo).containsExactly("LinhaDoBanco.java");
		}
	}

	@Test
	void ca29_3_nenhum_select_estrela_alimenta_resposta_do_painel_nem_da_sugestao() throws IOException {
		for (String pasta : List.of("painel", "sugestoes")) {
			try (Stream<Path> arquivos = Files.walk(FONTES.resolve(pasta))) {
				for (Path a : arquivos.filter(x -> x.toString().endsWith(".java")).toList()) {
					assertThat(leia(a)).as(a.getFileName().toString()).doesNotContain("SELECT *").doesNotContain("p.*");
				}
			}
		}
	}

	@Test
	void ca29_5_o_trabalhador_do_envio_em_massa_nao_tem_sql_nem_mapa_de_linha() throws IOException {
		String fonte = leia(FONTES.resolve("envios/TrabalhadorDoEnvioEmMassa.java"));
		assertThat(fonte).doesNotContain("jdbc.sql(").doesNotContain("JdbcClient").doesNotContain("Map<String, Object>");
		assertThat(leia(FONTES.resolve("envios/infra/RepositorioDoEnvioEmMassa.java"))).contains("JdbcClient").contains("jdbc.sql(");
		try (var linhas = Files.lines(FONTES.resolve("envios/TrabalhadorDoEnvioEmMassa.java"))) {
			assertThat(linhas.count()).as("linhas do trabalhador").isLessThan(600);
		}
	}

	@Test
	void ca29_6_cada_ferramenta_da_assistente_e_uma_classe_e_o_registro_nao_tem_sql() throws IOException {
		for (String nome : List.of("BuscarLogs", "EstadoNumeros", "SituacaoIntegracao", "PedidosRecentes", "ConfigNumero", "MensagensConversa",
				"LerDocumento")) {
			assertThat(FONTES.resolve("assistente/Ferramenta" + nome + ".java")).as(nome).exists();
		}
		String registro = leia(FONTES.resolve("assistente/FerramentasDaAssistente.java"));
		assertThat(registro).doesNotContain("jdbc.sql(");
	}

	private static String leia(Path arquivo) {
		try {
			return Files.readString(arquivo);
		}
		catch (IOException falha) {
			throw new IllegalStateException(arquivo.toString(), falha);
		}
	}
}
