package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * CAF3.12 (spec F3, F3a, D2 e D10): as tarefas de fundo percorrem os clientes por um ponto só ({@code PercursoDosClientes}). Em {@code src/main}: nenhuma
 * marca {@code // F3}; o {@code ClienteDaInstalacao} só é injetado pela lista fechada da D10; nenhum laço de fundo liga um cliente fixo
 * ({@code ContextoDoCliente.executar(instalacao...)}) fora da rotina da Central.
 */
class TarefasDeFundoNoFonteTest {

	private static final Path FONTES = Path.of("src/main/java");
	private static final String RAIZ = "br/com/confirmia/assistente/";

	/** D10: o que ainda injeta o cliente da instalação, cada um com o motivo. */
	private static final List<String> USAM_O_CLIENTE_DA_INSTALACAO = List.of(
			// a classe do próprio cliente da instalação e a conferência dele na subida
			RAIZ + "base/cliente/ClienteDaInstalacao.java", RAIZ + "base/cliente/ConferenciaDoClienteDaInstalacao.java",
			// o master, o gateway e a Central resolvem para o cliente da instalação até a F4
			RAIZ + "base/cliente/FiltroDoCliente.java", RAIZ + "base/cliente/ResolvedorDoCliente.java",
			// logs só do cliente da instalação (F2b, D11)
			RAIZ + "base/seguranca/Permissoes.java", RAIZ + "atendimento/assistente/FerramentasDaAssistente.java",
			// a Central é uma por instalação (D4); o pool do gravador de logs nasce no cliente da instalação (a leitura dos tokens é global, D5)
			RAIZ + "central/RotinaDaCentral.java", RAIZ + "logs/RegistroDoServidor.java",
			// o passe entre painéis confere no cliente da instalação e só então abre a camada da equipe (F4a, D7)
			RAIZ + "sessao/PasseController.java",
			// o número de um cliente que não é o da instalação tem prefixo, limite e termo de risco; o da instalação não muda (C1, D14)
			RAIZ + "base/limites/PortaoDoNumeroNovo.java",
			// a tarefa dos relatórios nunca emite para o cliente da instalação, que é a operação e não uma clínica em teste (R, CAR.23)
			RAIZ + "atendimento/relatorios/MarcosDoRelatorio.java",
			// o aviso do fim do teste também nunca vai para o cliente da instalação, que não é uma clínica em teste (J, CAJ.6)
			RAIZ + "base/avisos/AvisoDoFimDoTeste.java",
			// a cobrança nunca nasce para o cliente da instalação, que é a operação e não uma assinatura (A, CAA.2); a régua, o reprocesso e a conciliação percorrem assinaturas na camada
			// da equipe, não clientes (D12), e por isso não passam pelo percurso nem ligam cliente fixo
			RAIZ + "base/equipe/cobranca/Cobranca.java");

	private static List<Path> arquivos() throws IOException {
		try (Stream<Path> todos = Files.walk(FONTES)) {
			return todos.filter(a -> a.toString().endsWith(".java")).toList();
		}
	}

	private static String caminho(Path arquivo) {
		return FONTES.relativize(arquivo).toString().replace('\\', '/');
	}

	@Test
	void caf3_12_nenhuma_marca_f3_sobra_no_fonte() throws IOException {
		var marcas = new ArrayList<String>();
		var padrao = Pattern.compile("//\\s*F3\\b");
		for (Path arquivo : arquivos()) {
			List<String> linhas = Files.readAllLines(arquivo);
			for (int i = 0; i < linhas.size(); i++) {
				if (padrao.matcher(linhas.get(i)).find()) {
					marcas.add(caminho(arquivo) + ":" + (i + 1));
				}
			}
		}
		assertThat(marcas).isEmpty();
	}

	@Test
	void caf3_12_so_a_lista_da_d10_injeta_o_cliente_da_instalacao() throws IOException {
		var usam = new TreeSet<String>();
		for (Path arquivo : arquivos()) {
			if (Files.readString(arquivo).contains("ClienteDaInstalacao")) {
				usam.add(caminho(arquivo));
			}
		}
		assertThat(usam).containsExactlyInAnyOrderElementsOf(USAM_O_CLIENTE_DA_INSTALACAO);
	}

	@Test
	void caf3_12_nenhum_laco_de_fundo_liga_um_cliente_fixo_fora_da_rotina_da_central() throws IOException {
		var fixos = new ArrayList<String>();
		var padrao = Pattern.compile("ContextoDoCliente\\.executar\\(\\s*\\w*[iI]nstalacao");
		for (Path arquivo : arquivos()) {
			String texto = Files.readString(arquivo);
			if (padrao.matcher(texto).find() && !caminho(arquivo).equals(RAIZ + "central/RotinaDaCentral.java")) {
				fixos.add(caminho(arquivo));
			}
		}
		assertThat(fixos).isEmpty();
	}

	@Test
	void caf3_12_o_percurso_e_o_unico_que_lista_os_clientes() throws IOException {
		var listam = new ArrayList<String>();
		for (Path arquivo : arquivos()) {
			String texto = Files.readString(arquivo);
			if (texto.contains("clientes_do_percurso") && !caminho(arquivo).equals(RAIZ + "base/cliente/PercursoDosClientes.java")) {
				listam.add(caminho(arquivo));
			}
		}
		assertThat(listam).isEmpty();
	}
}
