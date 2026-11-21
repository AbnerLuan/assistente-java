package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.nucleo.TokenNoLog;

/**
 * CA11c.19 (D15): o corpo do fio do cliente HTTP sai como {@code [corpo]} em TODAS as linhas de corpo, também nos pedaços
 * seguintes de uma resposta maior que o buffer do Apache HC (que saem em outras linhas, começando no meio do JSON). Linha de
 * status, cabeçalhos, tamanho de chunk e linha em branco ficam intactos.
 */
class CentralCorpoNoFioTest {

	private static final String MARCADOR = "MARCADOR-SINTETICO-DO-CORPO-7731";

	private static String linha(String sentido, String conteudo) {
		return "http-" + (sentido.equals(">>") ? "outgoing" : "incoming") + "-7 " + sentido + " \"" + conteudo + "\"";
	}

	@Test
	void ca11c_19_resposta_em_varias_linhas_mascara_todas_as_de_corpo_e_preserva_o_resto() {
		var entrada = new ArrayList<String>();
		var intactas = new ArrayList<String>();
		// ida
		intactas.add(linha(">>", "POST /api/v1/integracao/lancamentos HTTP/1.1[\\r][\\n]"));
		intactas.add(linha(">>", "Content-Type: application/json[\\r][\\n]"));
		intactas.add(linha(">>", "Content-Length: 61[\\r][\\n]"));
		intactas.add(linha(">>", "[\\r][\\n]"));
		entrada.addAll(intactas);
		var corpos = new ArrayList<String>();
		corpos.add(linha(">>", "{\"tipo\":\"DESPESA\",\"valor\":\"45,90\",\"descricao\":\"" + MARCADOR + "\"}"));
		// volta
		var intactasVolta = List.of(linha("<<", "HTTP/1.1 200 OK[\\r][\\n]"), linha("<<", "Content-Type: application/json[\\r][\\n]"),
				linha("<<", "Transfer-Encoding: chunked[\\r][\\n]"), linha("<<", "[\\r][\\n]"), linha("<<", "1f40[\\r][\\n]"));
		entrada.addAll(intactasVolta);
		intactas.addAll(intactasVolta);
		corpos.add(linha("<<", "{\"itens\":[{\"id\":1,\"obs\":\"" + MARCADOR + "\",\"valor\":10.5,\"descricao\":\"" + MARCADOR + "\"},{\"id\":2,"));
		corpos.add(linha("<<", "obs\":\"" + MARCADOR + "\",\"valor\":20.5,\"descricao\":\"" + MARCADOR + "\"},{\"id\":3,"));
		corpos.add(linha("<<", "valor\":30.5,\"descricao\":\"" + MARCADOR + "\",\"obs\":\"x\"}]}"));
		corpos.add(linha("<<", "descricao\":\"" + MARCADOR + "\"]"));
		entrada.addAll(corpos);
		var fim = List.of(linha("<<", "[\\r][\\n]"), linha("<<", "0[\\r][\\n]"), linha("<<", "[\\r][\\n]"));
		entrada.addAll(fim);
		intactas.addAll(fim);

		String[] saida = TokenNoLog.mascarar(String.join("\n", entrada)).split("\n", -1);

		assertThat(saida).hasSize(entrada.size());
		assertThat(String.join("\n", saida)).doesNotContain(MARCADOR).doesNotContain("valor").doesNotContain("descricao");
		for (int i = 0; i < entrada.size(); i++) {
			if (corpos.contains(entrada.get(i))) {
				assertThat(saida[i]).as("linha de corpo %s", i).contains("[corpo]");
				assertThat(saida[i]).matches("http-(outgoing|incoming)-7 (>>|<<) \"\\[corpo\\]\"");
			}
			else {
				assertThat(saida[i]).as("linha intacta %s", i).isEqualTo(entrada.get(i));
			}
		}
		assertThat(intactas).allSatisfy(l -> assertThat(TokenNoLog.mascarar(l)).isEqualTo(l));
	}

	@Test
	void ca11c_19_mascara_idempotente_e_so_linhas_do_fio() {
		String l = linha("<<", "obs\":\"" + MARCADOR + "\"}");
		String uma = TokenNoLog.mascarar(l);
		assertThat(uma).isEqualTo("http-incoming-7 << \"[corpo]\"");
		assertThat(TokenNoLog.mascarar(uma)).isEqualTo(uma);
		// texto que não é do fio do cliente HTTP não é tocado
		assertThat(TokenNoLog.mascarar("obs=" + MARCADOR)).isEqualTo("obs=" + MARCADOR);
	}
}
