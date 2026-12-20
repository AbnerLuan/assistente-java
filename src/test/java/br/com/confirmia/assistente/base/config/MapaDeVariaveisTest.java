package br.com.confirmia.assistente.base.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PropriedadesDoMain;

/**
 * Spec 18b, D15 (CA18.13): o mapa de variaveis de ambiente do PESSOAL. Varre o {@code src/main} (propriedades, constantes do
 * {@code nucleo/Segredos}, {@code @Value} e {@code System.getenv}) e confere a tabela de "Arquivos e interfaces" da spec: cada nome que
 * o Python le no PESSOAL ou e lido pelo Java ou esta marcado "nao lida"; nenhuma leitura fica fora da tabela.
 */
class MapaDeVariaveisTest {

	/** Lidas pelo Java (mesmo nome do Python), exceto as "novas" da 18b/18c (TRANSCRITOR_URL, DOCS_DIR, PAINEL_DIR). */
	private static final Set<String> LIDAS = Set.of("PERFIL", "ASSISTENTE_DB_URL", "ASSISTENTE_DB_USUARIO", "ASSISTENTE_DB_SENHA", "ASSISTENTE_DB_DONO_USUARIO",
			"ASSISTENTE_DB_DONO_SENHA", "ASSISTENTE_FUSO", "EVOLUTION_URL", "EVOLUTION_KEY", "EVOLUTION_INSTANCE",
			"BOT_URL_INTERNA", "WEBHOOK_SECRET", "JWT_SECRET", "PAINEL_MASTER_SECRET", "PAINEL_OUTRO_URL", "MEU_NUMERO",
			"ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL", "CENTRAL_URL", "CENTRAL_TOKEN", "CENTRAL_NUMERO", "HC_NUMEROS_URL",
			"TRANSCRITOR_URL", "DOCS_DIR", "PAINEL_DIR");
	/** "Nao lida", com o motivo: BOT_LID so o bootstrap usa (D5); WHISPER_* sao do transcritor (18c). */
	private static final Set<String> NAO_LIDAS = Set.of("BOT_LID", "WHISPER_MODELO", "WHISPER_DEVICE", "WHISPER_COMPUTE");
	/** So do ATENDIMENTO (specs 12a/12b/17): fora do mapa do PESSOAL, mas legitimas. */
	private static final Set<String> SO_ATENDIMENTO = Set.of("ATENDIMENTO_PROVEDOR", "ATENDIMENTO_LLM_CONCORRENCIA", "ATENDIMENTO_LLM_MODO",
			"RETENCAO_MENSAGENS_DIAS", "RETENCAO_PEDIDOS_DIAS", "ASSISTENTE_TECNICA_MODELO",
			// spec P: a chave do painel do cliente e o WhatsApp do suporte (só mostrados, nunca enviados)
			"PAINEL_CLIENTE_ATIVO", "SUPORTE_WHATSAPP",
			// spec C, C2: o cadastro por e-mail (a chave geral, o endereço dos links, a equipe que recebe os avisos e o provedor de e-mail)
			"EMAIL_API_KEY", "CADASTRO_ABERTO", "ENDERECO_PUBLICO_DO_PAINEL", "EMAIL_DA_EQUIPE", "EMAIL_PROVEDOR", "EMAIL_URL", "EMAIL_REMETENTE",
			"EMAIL_RESPONDER_PARA",
			// spec C, C4: entrar com Google (a chave e as credenciais do cliente OAuth; o segredo nunca vai a log, resposta, prompt ou banco)
			"GOOGLE_LOGIN_ATIVO", "GOOGLE_OAUTH_CLIENT_ID", "GOOGLE_OAUTH_CLIENT_SECRET",
			// retomada: o segredo do HMAC da lista de supressão
			"RETOMADA_SUPRESSAO_SEGREDO",
			// spec A, cobrança: o modo da régua, as chaves do Asaas e do webhook, a URL e os dois segredos (a chave da API e o token do webhook nunca vão a log, resposta, prompt ou banco)
			"COBRANCA_REGUA_MODO", "ASAAS_ATIVO", "ASAAS_URL", "ASAAS_WEBHOOK_ATIVO", "ASAAS_API_KEY", "ASAAS_WEBHOOK_TOKEN",
			// spec AG1: a chave geral da agenda (padrão desligada)
			"AGENDA_ATIVO",
			// spec medicao-do-cadastro: a medição do cadastro (Umami e pixel da Meta, desligados por padrão). Nenhuma é segredo: o navegador precisa da URL do script, do id do site e do id do pixel
			"MEDICAO_UMAMI_ATIVO", "MEDICAO_UMAMI_SCRIPT_URL", "MEDICAO_UMAMI_WEBSITE_ID", "MEDICAO_META_PIXEL_ATIVO", "MEDICAO_META_PIXEL_ID",
			// spec Meta, Lote 1: a API oficial do WhatsApp (desligada por padrão; o segredo do app, o token de verificação do webhook e a chave de cifra nunca vão a log, resposta, prompt ou banco)
			"META_ATIVO", "META_GRAPH_URL", "META_GRAPH_VERSAO", "META_APP_ID", "META_APP_SECRET", "META_WEBHOOK_VERIFY_TOKEN", "META_CHAVE_CIFRA");
	/** Do processo ou da imagem, sem leitura no codigo. */
	private static final Set<String> DA_IMAGEM = Set.of("TZ", "SERVER_PORT");

	private static final Path MAIN = Path.of("src/main");
	private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]+)[:}]");
	private static final Pattern SEGREDOS = Pattern.compile("ler\\(\"([A-Z][A-Z0-9_]+)\"");
	private static final Pattern VALUE_NO_JAVA = Pattern.compile("@Value\\(\"\\$\\{([A-Z][A-Z0-9_]+)[:}]");
	private static final Pattern GETENV = Pattern.compile("getenv\\(\"([A-Z][A-Z0-9_]+)\"\\)");

	private static String lerArquivo(Path p) {
		try {
			return Files.readString(p, StandardCharsets.UTF_8);
		}
		catch (IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
	}

	private static List<Path> arquivosDoMain() throws IOException {
		try (Stream<Path> todos = Files.walk(MAIN)) {
			return todos.filter(Files::isRegularFile).toList();
		}
	}

	private static Set<String> lidasNoCodigo() throws IOException {
		var nomes = new LinkedHashSet<String>();
		for (Path p : arquivosDoMain()) {
			String nome = p.getFileName().toString();
			String texto = lerArquivo(p);
			if (nome.endsWith(".properties") || nome.endsWith(".java") || nome.endsWith(".xml") || nome.endsWith(".yml")) {
				// ${VAR} solto em Javadoc nao e leitura: no .java so contam @Value, ler("X") e getenv("X")
				List<Pattern> padroes = nome.endsWith(".java") ? List.of(VALUE_NO_JAVA, SEGREDOS, GETENV)
						: List.of(PLACEHOLDER);
				for (Pattern padrao : padroes) {
					Matcher m = padrao.matcher(texto);
					while (m.find()) {
						nomes.add(m.group(1));
					}
				}
			}
		}
		return nomes;
	}

	@Test
	void ca18_13_cada_nome_marcado_como_lido_aparece_no_application_properties_ou_nas_constantes_dos_segredos() throws IOException {
		Set<String> achadas = lidasNoCodigo();
		for (String nome : LIDAS) {
			assertThat(achadas).as("o Java deveria ler " + nome).contains(nome);
		}
	}

	@Test
	void ca18_13_os_marcados_nao_lida_nao_aparecem_em_lugar_nenhum_do_src_main() throws IOException {
		for (Path p : arquivosDoMain()) {
			String texto = lerArquivo(p);
			for (String nome : NAO_LIDAS) {
				assertThat(texto).as(nome + " em " + p).doesNotContain(nome);
			}
		}
	}

	@Test
	void ca18_13_nenhuma_leitura_de_ambiente_do_src_main_fica_fora_da_tabela() throws IOException {
		var fora = new LinkedHashSet<>(lidasNoCodigo());
		fora.removeAll(LIDAS);
		fora.removeAll(SO_ATENDIMENTO);
		fora.removeAll(DA_IMAGEM);
		assertThat(fora).as("variaveis lidas no src/main e ausentes da tabela da D15").isEmpty();
	}

	@Test
	void ca18_13_as_variaveis_da_imagem_tem_linha_no_application_properties() {
		assertThat(PropriedadesDoMain.ler("assistente.painel.dir")).isEqualTo("${PAINEL_DIR:static}");
		assertThat(PropriedadesDoMain.ler("assistente.docs.dir")).startsWith("${DOCS_DIR:");
		assertThat(PropriedadesDoMain.ler("assistente.transcritor.url")).startsWith("${TRANSCRITOR_URL:");
	}

	@Test
	void ca18_13_a_unica_variavel_nova_do_pessoal_e_transcritor_url_e_o_perfil_padrao_e_pessoal() {
		assertThat(PropriedadesDoMain.ler("assistente.perfil")).isEqualTo("${PERFIL:PESSOAL}");
		// F1c: o banco é o PostgreSQL de cada instalação (a variável do arquivo SQLite saiu); sem padrão, a subida falha sem as variáveis
		assertThat(PropriedadesDoMain.ler("spring.datasource.url")).isEqualTo("${ASSISTENTE_DB_URL}");
		assertThat(PropriedadesDoMain.ler("spring.datasource.username")).isEqualTo("${ASSISTENTE_DB_USUARIO}");
		assertThat(PropriedadesDoMain.ler("spring.datasource.password")).isEqualTo("${ASSISTENTE_DB_SENHA}");
		assertThat(PropriedadesDoMain.ler("spring.flyway.user")).isEqualTo("${ASSISTENTE_DB_DONO_USUARIO}");
		assertThat(PropriedadesDoMain.ler("spring.flyway.password")).isEqualTo("${ASSISTENTE_DB_DONO_SENHA}");
		assertThat(PropriedadesDoMain.ler("assistente.fuso")).isEqualTo("${ASSISTENTE_FUSO:}");
	}
}
