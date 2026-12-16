package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * A camada da equipe só se alcança pelo caminho explícito (spec F4, F4a, D2 e D3, CAF4.15): o SQL que cita o schema {@code equipe} só existe em {@code base/equipe/}
 * (e na conferência de subida do isolamento, que lê o catálogo), {@code app.camada} só em {@code base/cliente/}, e só {@code base/equipe} e {@code base/cliente}
 * chamam {@code naCamadaDaEquipe} e {@code entrarNoCliente}.
 */
class CamadaDaEquipeNoFonteTest {

	private static final Path FONTES = Path.of("src/main/java");
	private static final String RAIZ = "br/com/confirmia/assistente/";
	private static final String EQUIPE = RAIZ + "base/equipe/";
	private static final String CLIENTE = RAIZ + "base/cliente/";
	/** Uma tabela, função ou schema da camada citados em SQL: {@code equipe.<nome>} ou {@code 'equipe'} (nome de schema em consulta ao catálogo). */
	private static final Pattern SCHEMA = Pattern.compile(
			"\\bequipe\\.(membro|resumo_do_cliente|atendimento_de_suporte|alerta_da_equipe|acesso|conta|plano|assinatura|pagamento|preco_do_plano|condicao_comercial|evento_da_assinatura|evento_asaas|mudar_situacao_da_cobranca|fatos_da_cobranca|app_camada_atual|clientes|ativacao|ia_regras_fixas_versao|ia_regras_da_agenda_versao|ia_regras_da_agenda_publicada|ia_modelo_segmento_versao|ia_rascunho|ia_regras_fixas_publicada|ia_segmento_publicado|ia_segmento_versao|ia_segmentos_publicados|ia_segmento_do_cliente_atual|funcao_do_cliente|funcoes_do_cliente_atual|cadastro|codigo|tentativa|lead|criar_cliente|criar_cliente_completo|liberar_cliente|mudar_situacao_do_cliente|verificar_cadastro|redefinir_senha|recusar_\\w+)\\b|nspname = 'equipe'|'equipe'::regnamespace");

	private static List<String> ocorrencias(Pattern padrao, String... permitidos) throws IOException {
		var achadas = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(FONTES)) {
			for (Path arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String caminho = FONTES.relativize(arquivo).toString().replace('\\', '/');
				if (List.of(permitidos).stream().anyMatch(caminho::startsWith)) {
					continue;
				}
				List<String> linhas = Files.readAllLines(arquivo);
				for (int i = 0; i < linhas.size(); i++) {
					String linha = linhas.get(i).strip();
					// comentário não é SQL
					if (!linha.startsWith("*") && !linha.startsWith("//") && !linha.startsWith("/*") && padrao.matcher(linha).find()) {
						achadas.add(caminho + ":" + (i + 1));
					}
				}
			}
		}
		return achadas;
	}

	@Test
	void caf4_15_o_sql_do_schema_equipe_so_existe_em_base_equipe_e_na_conferencia_do_isolamento() throws IOException {
		assertThat(ocorrencias(SCHEMA, EQUIPE, CLIENTE + "ConferenciaDoIsolamento.java")).isEmpty();
	}

	@Test
	void caf4_15_app_camada_so_aparece_em_base_cliente() throws IOException {
		assertThat(ocorrencias(Pattern.compile("app\\.camada"), CLIENTE)).isEmpty();
	}

	@Test
	void caf4_15_so_base_equipe_e_base_cliente_chamam_o_caminho_explicito() {
		JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("br.com.confirmia.assistente");
		var caminhoExplicito = new DescribedPredicate<JavaMethodCall>("chama o caminho explícito da equipe no ContextoDoCliente") {
			@Override
			public boolean test(JavaMethodCall chamada) {
				return chamada.getTargetOwner().isEquivalentTo(ContextoDoCliente.class)
						&& List.of("naCamadaDaEquipe", "entrarNoCliente", "daEquipe").contains(chamada.getName());
			}
		};
		noClasses().that().resideOutsideOfPackages("..base.equipe..", "..base.cliente..").should().callMethodWhere(caminhoExplicito)
				.because("a equipe só entra num cliente pelo caminho explícito e auditado (spec F4, D3)").check(classes);
	}

	@Test
	void s3_naCamadaDoProprioAcesso_so_e_chamada_em_base_equipe() {
		JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("br.com.confirmia.assistente");
		var proprioAcesso = new DescribedPredicate<JavaMethodCall>("chama naCamadaDoProprioAcesso do ContextoDoCliente") {
			@Override
			public boolean test(JavaMethodCall chamada) {
				return chamada.getTargetOwner().isEquivalentTo(ContextoDoCliente.class) && chamada.getName().equals("naCamadaDoProprioAcesso");
			}
		};
		noClasses().that().resideOutsideOfPackages("..base.equipe..").should().callMethodWhere(proprioAcesso)
				.because("só o AcessosDaEquipe abre a camada de dentro da sessão de acesso, e só para o próprio acesso (spec Suporte, S3)").check(classes);
		assertThat(classes.stream().filter(c -> c.getPackageName().contains("base.equipe")).flatMap(c -> c.getMethodCallsFromSelf().stream())
				.filter(proprioAcesso::test)).as("a regra não pode passar vazia").isNotEmpty();
	}

	@Test
	void caf4_15_a_busca_no_fonte_acha_de_verdade_o_que_procura() throws IOException {
		// a regra não pode passar vazia: em base/equipe o schema aparece
		assertThat(ocorrencias(SCHEMA, RAIZ + "nada-permitido/")).isNotEmpty().anyMatch(o -> o.startsWith(EQUIPE));
	}
}
