package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * CAF2.12 (spec F2, D16): o RLS é o mecanismo único. Em {@code src/main}, {@code tenant_id} e {@code app.tenant_id} só aparecem em {@code base/cliente/}
 * (e nas migrações, que não são Java) e nos alvos {@code ON CONFLICT(tenant_id, ...)} das chaves por cliente; {@code ScopedValue}, só em
 * {@code base/cliente/}.
 */
class IsolamentoPorClienteNoFonteTest {

	private static final Path FONTES = Path.of("src/main/java");
	private static final String CLIENTE = "br/com/confirmia/assistente/base/cliente/";

	private static List<String> ocorrencias(String procurado, boolean permiteOnConflict) throws IOException {
		var achadas = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(FONTES)) {
			for (Path arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String caminho = FONTES.relativize(arquivo).toString().replace('\\', '/');
				if (caminho.startsWith(CLIENTE)) {
					continue;
				}
				List<String> linhas = Files.readAllLines(arquivo);
				for (int i = 0; i < linhas.size(); i++) {
					String linha = linhas.get(i);
					if (linha.contains(procurado) && !(permiteOnConflict && linha.contains("ON CONFLICT(tenant_id, "))) {
						achadas.add(caminho + ":" + (i + 1));
					}
				}
			}
		}
		return achadas;
	}

	@Test
	void caf2_12_tenant_id_so_aparece_em_base_cliente_e_nos_alvos_de_on_conflict() throws IOException {
		assertThat(ocorrencias("tenant_id", true)).isEmpty();
	}

	@Test
	void caf2_12_app_tenant_id_so_aparece_em_base_cliente() throws IOException {
		assertThat(ocorrencias("app.tenant_id", false)).isEmpty();
	}

	@Test
	void caf2_12_scoped_value_so_aparece_em_base_cliente() throws IOException {
		assertThat(ocorrencias("ScopedValue", false)).isEmpty();
	}

	@Test
	void caf2_12_nenhuma_classe_nova_usa_thread_virtual_ou_executor_sem_propagar() throws IOException {
		// Todo ponto que entrega trabalho a outra thread propaga o cliente (D3): a lista abaixo é a de hoje, cada uma com o motivo
		var semPropagar = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(FONTES)) {
			for (Path arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String caminho = FONTES.relativize(arquivo).toString().replace('\\', '/');
				String texto = Files.readString(arquivo);
				boolean entregaAOutraThread = texto.contains("Thread.ofVirtual()") && (texto.contains(".start(") || texto.contains(".unstarted("));
				if (entregaAOutraThread && !texto.contains("ContextoDoCliente") && !SEM_BANCO.contains(caminho)) {
					semPropagar.add(caminho);
				}
			}
		}
		assertThat(semPropagar).isEmpty();
	}

	/** Threads que não tocam em tabela de negócio: a lista é fechada (arquivo novo com thread entra aqui só com motivo). */
	private static final List<String> SEM_BANCO = List.of(
			// spec D (D1): a busca de CEP roda o pedido ao ViaCEP numa thread só para cobrir o limite TOTAL de 3 s; não toca em banco
			"br/com/confirmia/assistente/base/equipe/cadastral/BuscaDeCep.java",
			// espera o prazo do desligamento do Spring: só chama stop()
			"br/com/confirmia/assistente/webhook/DrenagemDoWebhook.java",
			// F3a: o laço fica fora de qualquer cliente de propósito; cada volta liga o cliente pelo PercursoDosClientes
			"br/com/confirmia/assistente/numeros/conexao/TarefasDeFundo.java", "br/com/confirmia/assistente/atendimento/TarefasDoAtendimento.java",
			// F3c: o laço do reprocesso fica fora de qualquer cliente de propósito; cada volta liga o cliente pelo PercursoDosClientes
			"br/com/confirmia/assistente/webhook/ReprocessoDoWebhook.java");
}
