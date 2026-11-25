package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA16.1, TRAVA ABSOLUTA (D4): o envio em massa e o pior caso de WhatsApp indevido (um lote de 500 telefones). Sem Spring (a subida e
 * montada a mao, como no TravaAbsolutaTest da 08): a subida recusada com a Evolution fora do loopback, nas duas variacoes de
 * {@code tarefas-de-fundo}; a mensagem exata da trava do trabalhador, sem o valor da URL; e a varredura de telefones fora do padrao
 * sintetico em fixture e teste (spec 20: os metodos sobre o script de paridade sairam com ele).
 *
 * <p>
 * Obs. para a implementacao: a trava do canal (08, Canais) tambem derruba a subida com a URL fora do loopback e pode vir antes da do
 * trabalhador; por isso a mensagem EXATA da D4 e conferida na unidade estatica {@code TrabalhadorDoEnvioEmMassa.conferirTrava}, e o
 * contexto so exige que a subida falhe citando {@code assistente.evolution-url} e sem o valor da URL.
 */
@Timeout(180)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class TravaAbsolutaDoEnvioTest {

	private static final String MENSAGEM_D4 = "Envio em massa: assistente.evolution-url fora do loopback com assistente.sem-rede=true; a subida foi recusada";
	private static final String URL_PROIBIDA = "https://evolution.exemplo.invalid";

	private static ConfigurableApplicationContext subir(String url, boolean tarefasDeFundo) {
		return new SpringApplicationBuilder(AssistenteApplication.class).profiles("test").web(WebApplicationType.SERVLET)
				.run("--assistente.perfil=ATENDIMENTO", "--assistente.evolution-instance=atend-teste", "--assistente.evolution-url=" + url,
						"--spring.datasource.url=" + PostgresDeTeste.migrado().url(), "--spring.main.banner-mode=off",
						"--server.port=0", "--assistente.lembretes.tarefas-de-fundo=false",
						"--assistente.atendimento.tarefas-de-fundo=" + tarefasDeFundo);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void ca16_1_o_contexto_atendimento_com_a_evolution_fora_do_loopback_nao_sobe_nem_com_o_laco_ligado(boolean tarefasDeFundo) {
		ConfigurableApplicationContext[] contexto = new ConfigurableApplicationContext[1];
		try {
			assertThatThrownBy(() -> contexto[0] = subir(URL_PROIBIDA, tarefasDeFundo)).as("a subida precisa falhar")
					.hasStackTraceContaining("assistente.evolution-url").satisfies(erro -> {
						var pilha = new StringBuilder();
						for (Throwable t = erro; t != null; t = t.getCause()) {
							pilha.append(t.getMessage()).append('\n');
						}
						assertThat(pilha.toString()).as("a mensagem nunca traz o valor da URL").doesNotContain("evolution.exemplo.invalid");
					});
		}
		finally {
			if (contexto[0] != null) {
				contexto[0].close();
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://exemplo.invalid", "https://evolution.exemplo.invalid", "http://10.0.0.5:8080", "http://127.0.0.1.exemplo.invalid",
			"http://localhost@exemplo.invalid", "http://[::2]:8080", ""})
	void ca16_1_a_trava_do_trabalhador_recusa_url_fora_do_loopback_com_sem_rede_com_a_mensagem_da_d4(String url) {
		assertThatThrownBy(() -> TrabalhadorDoEnvioEmMassa.conferirTrava(url, true)).isInstanceOf(IllegalStateException.class)
				.hasMessage(MENSAGEM_D4).satisfies(e -> {
					if (!url.isEmpty()) {
						assertThat(e.getMessage()).doesNotContain(url);
					}
				});
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1:1", "http://localhost:19601", "http://127.0.0.1:19601/"})
	void ca16_1_loopback_passa_e_sem_a_chave_sem_rede_qualquer_url_passa(String url) {
		assertThatCode(() -> TrabalhadorDoEnvioEmMassa.conferirTrava(url, true)).doesNotThrowAnyException();
		assertThatCode(() -> TrabalhadorDoEnvioEmMassa.conferirTrava("https://evolution.exemplo.invalid", false)).doesNotThrowAnyException();
	}

	// --- varredura de telefones ---

	private static final Pattern TELEFONE_NO_TEXTO = Pattern.compile("(?<![0-9A-Za-z])55[0-9]{10,11}(?![0-9])");
	private static final Pattern PADRAO_SINTETICO = Pattern.compile("55119000000[0-9]{2}|5542911110000|5542922220000|5531[0-9]{8,9}|5541987654321|"
			+ "5511987654321|551134567890|551123456789|551154321000|551145678901|5511999990000|5500000000[0-9]{3}|5500987654321|551187654321");

	@Test
	void ca16_1_nenhum_telefone_fora_do_padrao_sintetico_em_fixture_ou_teste() throws Exception {
		var arquivos = new ArrayList<Path>();
		try (var pasta = Files.list(Path.of("src/test/java/br/com/confirmia/assistente/atendimento/envios"))) {
			pasta.filter(a -> a.toString().endsWith(".java")).forEach(arquivos::add);
		}
		for (Path arquivo : arquivos) {
			var m = TELEFONE_NO_TEXTO.matcher(Files.readString(arquivo));
			while (m.find()) {
				assertThat(m.group()).as(arquivo.getFileName() + ": telefone fora do padrao sintetico").matches(PADRAO_SINTETICO);
			}
		}
	}
}
