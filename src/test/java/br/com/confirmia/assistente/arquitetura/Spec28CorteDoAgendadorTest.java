package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/** CA28.3 (spec 28): o corte do Agendador. Só o RepositorioDePedidos tem JdbcClient/jdbc.sql, e nenhuma classe passa de 400 linhas. */
class Spec28CorteDoAgendadorTest {

	private static final String PACOTE = "br.com.confirmia.assistente.atendimento";
	private static final Path FONTES = Path.of("src/main/java/br/com/confirmia/assistente/atendimento");
	private static final List<String> CORTE = List.of("Agendador", "RecuperacaoNaSubida", "PreparacaoDoPedido", "ConferenciaDoEnvio",
			"NumerosDoAgendador", "EntregaDaResposta", "TransferenciaAutomatica", "ProcessamentoDaConversa", "Preparacao", "Preparado",
			"PedidoAoProvedor", "RepositorioDePedidos");
	private static final List<String> SEM_JDBC = CORTE.stream().filter(n -> !n.equals("RepositorioDePedidos")).toList();

	/** O repositório mora em {@code infra/} desde a F1b (D6); as demais classes do corte seguem na raiz. */
	private static Path fonte(String nome) {
		return nome.equals("RepositorioDePedidos") ? FONTES.resolve("infra").resolve(nome + ".java") : FONTES.resolve(nome + ".java");
	}

	@Test
	void ca28_3_as_classes_do_corte_existem() {
		for (String nome : CORTE) {
			assertThat(fonte(nome)).as(nome).exists();
		}
	}

	@Test
	void ca28_3_o_corte_menos_o_repositorio_nao_depende_de_jdbc_client() {
		JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages(PACOTE);
		assertThat(classes.stream().filter(c -> SEM_JDBC.contains(c.getSimpleName().split("\\$")[0])
				&& c.getPackageName().equals(PACOTE)).count()).as("classes do corte encontradas").isGreaterThanOrEqualTo(SEM_JDBC.size());
		noClasses().that().resideInAPackage(PACOTE).and().haveNameMatching(PACOTE.replace(".", "\\.") + "\\.(" + String.join("|", SEM_JDBC)
				+ ")(\\$.*)?").should().dependOnClassesThat().areAssignableTo(JdbcClient.class).check(classes);
	}

	@Test
	void ca28_3_o_corte_menos_o_repositorio_nao_tem_jdbc_sql_nem_import_de_jdbc() throws IOException {
		for (String nome : SEM_JDBC) {
			String fonte = Files.readString(fonte(nome));
			assertThat(fonte).as(nome).doesNotContain("jdbc.sql(").doesNotContain("JdbcClient").doesNotContain("JdbcTemplate");
		}
	}

	@Test
	void ca28_3_o_repositorio_de_pedidos_tem_o_jdbc() throws IOException {
		assertThat(Files.readString(fonte("RepositorioDePedidos"))).contains("JdbcClient").contains("jdbc.sql(");
	}

	@Test
	void ca28_3_nenhuma_classe_do_corte_passa_de_400_linhas() throws IOException {
		for (String nome : CORTE) {
			try (var linhas = Files.lines(fonte(nome))) {
				assertThat(linhas.count()).as("linhas de " + nome).isLessThanOrEqualTo(400);
			}
		}
	}
}
