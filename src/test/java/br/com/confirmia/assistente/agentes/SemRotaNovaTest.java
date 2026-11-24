package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.ia.ErroDaAnthropic;
import br.com.confirmia.assistente.ia.Espera;

/**
 * CA10.21: nenhuma rota nova nem mudada (os OpenAPI continuam batendo, conferidos pelos testes de contrato das specs 02 a 08): as
 * classes novas da spec 10 não declaram controller nem mapeamento HTTP.
 */
class SemRotaNovaTest {

	private static final List<String> NOVAS = List.of("ClienteAnthropic", "ErroDaAnthropic", "Espera", "LacoDoAgente", "RespostaComLlm",
			"RegistroDeFerramentas", "FerramentasDeLembrete", "BuscaNoHistorico", "SystemPromptDoAgente", "EscritaDoHistorico", "ExtracaoDeFatos",
			"ResumoDoHistorico", "TarefasDepoisDaMensagem", "CentralDoCerebro", "TabelaDePrecos", "ContagensDeUso", "RegistroDeUso",
			"EncaminhamentoHttp", "TranscritorHttp", "SemAcento", "ArgumentosDoPython", "PythonInt", "PythonStr", "Strptime");
	private static final Pattern ROTA = Pattern
			.compile("@(RestController|Controller|RequestMapping|GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping)\b");

	@Test
	void ca10_21_as_classes_novas_existem_e_nenhuma_declara_rota_http() throws IOException {
		var achadas = new ArrayList<String>();
		var comRota = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path p : arquivos.filter(f -> f.toString().endsWith(".java")).toList()) {
				String nome = p.getFileName().toString().replace(".java", "");
				if (NOVAS.contains(nome)) {
					achadas.add(nome);
					if (ROTA.matcher(Files.readString(p)).find()) {
						comRota.add(nome);
					}
				}
			}
		}
		assertThat(achadas).as("classes da spec 10 em src/main/java").containsAll(List.of("ClienteAnthropic", "LacoDoAgente", "RespostaComLlm",
				"RegistroDeFerramentas", "TarefasDepoisDaMensagem", "CentralDoCerebro", "TabelaDePrecos", "RegistroDeUso", "EncaminhamentoHttp",
				"TranscritorHttp"));
		assertThat(comRota).as("nenhuma rota nova no Java (CA10.21)").isEmpty();
	}
}
