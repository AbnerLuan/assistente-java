package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

/**
 * CAF3.24 (spec F3, F3b, decisão 2): nenhum contador de limite vive em memória em {@code base/limites} (sem campo estático mutável, sem coleção nem
 * contador atômico), e o módulo não depende de {@code atendimento}, {@code agentes} nem {@code webhook}.
 */
class LimitesNoFonteTest {

	private static final Path LIMITES = Path.of("src/main/java/br/com/confirmia/assistente/base/limites");

	@Test
	void caf3_24_base_limites_nao_guarda_contador_em_memoria() throws IOException {
		try (Stream<Path> arquivos = Files.list(LIMITES)) {
			for (Path arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String fonte = Files.readString(arquivo);
				for (String proibido : List.of("AtomicInteger", "AtomicLong", "LongAdder", "ConcurrentHashMap", "HashMap<", "static int ", "static long ",
						"volatile ")) {
					assertThat(fonte).as(arquivo.getFileName() + " tem " + proibido).doesNotContain(proibido);
				}
			}
		}
	}

	@Test
	void caf3_24_base_limites_nao_depende_de_atendimento_agentes_nem_webhook() {
		var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("br.com.confirmia.assistente");
		ArchRuleDefinition.noClasses().that().resideInAPackage("..base.limites..").should().dependOnClassesThat()
				.resideInAnyPackage("..atendimento..", "..agentes..", "..webhook..").check(classes);
	}
}
