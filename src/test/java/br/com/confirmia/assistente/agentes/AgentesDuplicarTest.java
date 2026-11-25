package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.painel.BaseDePainel;

/**
 * CA05.7: {@code POST /api/agentes/{id}/duplicar}: {@code nome (cópia)}, depois {@code nome (cópia 2)} e assim por
 * diante, o corte da base em 100 caracteres (pontos de código) e a cópia com prompt, modelo e ferramentas do original.
 * Portado de test_painel_api.py (duplicar). O nome da cópia em si está em {@link NomeDaCopiaTest}.
 */
class AgentesDuplicarTest extends BaseDePainel {

	private MvcResult duplicar(long id) {
		return semCorpo("POST", "/api/agentes/" + id + "/duplicar", tokenDoDono());
	}

	private String nomeDaCopia(long id) {
		var r = duplicar(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("nome").asString();
	}

	@Test
	void ca05_7_copia_campos_numera_e_mantem_o_original() {
		long id = agente("Vendas", "p 🎉", "claude-opus-5", "[\"lembretes\"]", 0);
		var nomes = new ArrayList<String>();
		for (int i = 0; i < 4; i++) {
			var r = duplicar(id);
			assertThat(status(r)).isEqualTo(201);
			var c = corpo(r);
			assertThat(c.get("system_prompt").asString()).isEqualTo("p 🎉");
			assertThat(c.get("modelo").asString()).isEqualTo("claude-opus-5");
			assertThat(textos(c.get("ferramentas"))).containsExactly("lembretes");
			assertThat(c.get("ativo").isBoolean()).isTrue();
			assertThat(c.get("ativo").asBoolean()).isFalse();
			assertThat(c.get("id").asLong()).isNotEqualTo(id);
			assertThat(c.get("criado_em").asString()).isEqualTo(agoraLocal());
			assertThat(c.get("atualizado_em").asString()).isEqualTo(agoraLocal());
			nomes.add(c.get("nome").asString());
		}
		assertThat(nomes).containsExactly("Vendas (cópia)", "Vendas (cópia 2)", "Vendas (cópia 3)", "Vendas (cópia 4)");
		assertThat(linhaDoAgente(id)).containsEntry("nome", "Vendas").containsEntry("criado_em", "2026-10-01T00:00:00");
		// port: test_duplicar_copia_campos_e_numera
	}

	@Test
	void ca05_7_a_copia_leva_o_json_das_ferramentas_do_banco_como_esta() {
		// o jsonb do PostgreSQL guarda o JSON normalizado (com espaço depois da vírgula); a cópia leva o que a coluna tem
		long id = agente("Cru", "p", "m", "[\"web_search\",\"rm_rf\"]", 1);
		var r = duplicar(id);
		assertThat(status(r)).isEqualTo(201);
		assertThat(linhaDoAgente(inteiro(r, "id"))).containsEntry("ferramentas_json", "[\"web_search\", \"rm_rf\"]");
		assertThat(textos(corpo(r).get("ferramentas"))).containsExactly("web_search");
	}

	@Test
	void ca05_7_copia_da_copia() {
		long id = agente("A");
		var copia = corpo(duplicar(id));
		assertThat(nomeDaCopia(copia.get("id").asLong())).isEqualTo("A (cópia) (cópia)");
		// port: test_duplicar_copia_da_copia
	}

	@Test
	void ca05_7_preenche_buraco_e_pula_nomes_ocupados() {
		long id = agente("B");
		agente("B (cópia)");
		agente("B (cópia 2)");
		agente("B (cópia 4)");
		assertThat(nomeDaCopia(id)).isEqualTo("B (cópia 3)");
		assertThat(nomeDaCopia(id)).isEqualTo("B (cópia 5)");
		// port: test_duplicar_preenche_buraco_e_pula_nomes_ocupados
	}

	@Test
	void ca05_7_trinta_copias_seguidas_sem_colisao() {
		long id = agente("C");
		var nomes = new HashSet<String>();
		for (int i = 0; i < 30; i++) {
			nomes.add(nomeDaCopia(id));
		}
		assertThat(nomes).hasSize(30);
		// port: test_duplicar_muitas_vezes_sem_colisao
	}

	@ParameterizedTest
	@ValueSource(strings = {"مرحبا (cópia)", "(cópia)", "D (cópia 2)"})
	void ca05_7_nomes_estranhos_ganham_o_sufixo(String nome) {
		long id = agente(nome);
		assertThat(nomeDaCopia(id)).isEqualTo(nome + " (cópia)");
		assertThat(nomeDaCopia(id)).isEqualTo(nome + " (cópia 2)");
		// port: test_duplicar_nomes_estranhos
	}

	@Test
	void ca05_7_nome_com_nul_nao_chega_a_existir_para_duplicar_e_o_post_da_422() {
		// o PostgreSQL não grava NUL em texto: o agente "a<NUL>b" que o teste do SQLite semeava agora é recusado já na criação
		espera(post("/api/agentes", tokenDoDono(), mapa("nome", "a" + (char) 0 + "b", "system_prompt", "p")), 422,
				"texto com caractere inválido (NUL)");
		assertThat(contarAgentes()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"x10000", "emoji500", "espacos_no_corte", "x100"})
	void ca05_7_nome_enorme_inserido_no_banco_cabe_em_100_e_as_copias_nao_colidem(String caso) {
		String nome = switch (caso) {
			case "x10000" -> "x".repeat(10_000);
			case "emoji500" -> "🎉".repeat(500);
			case "espacos_no_corte" -> "y".repeat(95) + " ".repeat(5) + "z".repeat(50);
			default -> "n".repeat(100);
		};
		long id = agente(nome);
		var nomes = new ArrayList<String>();
		JsonNodeHolder ultima = new JsonNodeHolder();
		for (int n = 1; n <= 12; n++) {
			var r = duplicar(id);
			assertThat(status(r)).as(texto(r)).isEqualTo(201);
			String copia = corpo(r).get("nome").asString();
			assertThat(PythonTexto.tamanho(copia)).as("pontos de código").isLessThanOrEqualTo(100);
			String sufixo = n == 1 ? " (cópia)" : " (cópia " + n + ")";
			assertThat(copia).endsWith(sufixo);
			String base = copia.substring(0, copia.length() - sufixo.length());
			assertThat(base).isNotEmpty().isEqualTo(PythonTexto.strip(base));
			assertThat(nome).startsWith(base);
			nomes.add(copia);
			ultima.id = corpo(r).get("id").asLong();
		}
		assertThat(new HashSet<>(nomes)).hasSize(nomes.size());
		// a cópia volta pela própria API (PUT sem renomear) sem 422
		var copia = corpo(obter("/api/agentes/" + ultima.id, tokenDoDono()));
		var corpoPut = mapa("nome", copia.get("nome").asString(), "system_prompt", copia.get("system_prompt").asString(),
				"modelo", copia.get("modelo").asString(), "ferramentas", List.of(), "ativo", copia.get("ativo").asBoolean());
		assertThat(status(put("/api/agentes/" + ultima.id, tokenDoDono(), corpoPut))).isEqualTo(200);
		// port: test_duplicar_nomes_enormes_inseridos_no_banco_cabem_em_100, test_duplicar_nome_no_limite_do_painel_cabe_no_painel
	}

	private static final class JsonNodeHolder {

		long id;
	}

	@Test
	void ca05_7_a_copia_nao_leva_as_conversas() {
		long id = agente("E");
		long n = principal("teste");
		conversa(n, "5500000000001@s.whatsapp.net", "AGENTE", id, 1, null);
		var copia = corpo(duplicar(id));
		var r = obter("/api/agentes/" + copia.get("id").asLong() + "/conversas", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).size()).isZero();
		// port: test_duplicar_nao_copia_conversas
	}

	@Test
	void ca05_7_id_inexistente_da_404_e_id_fora_da_faixa_da_422_sem_criar_nada() {
		long antes = contarAgentes();
		espera(duplicar(9999), 404, "Agente não encontrado");
		for (String id : new String[]{"0", "-1", "9223372036854775808", "abc"}) {
			var r = semCorpo("POST", "/api/agentes/" + id + "/duplicar", tokenDoDono());
			assertThat(status(r)).as(id).isEqualTo(422);
		}
		assertThat(contarAgentes()).isEqualTo(antes);
		// port: test_duplicar_id_ruim
	}

	@Test
	void ca05_7_dez_duplicacoes_simultaneas_dao_dez_nomes_diferentes_todas_201() throws Exception {
		long id = agente("F");
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> duplicar(id));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas.stream().map(r -> status(r)).toList()).containsOnly(201);
		var nomes = new HashSet<String>();
		respostas.forEach(r -> nomes.add(corpo(r).get("nome").asString()));
		assertThat(nomes).hasSize(10);
		assertThat(contarAgentes()).isEqualTo(11);
		// port: test_duplicar_simultaneo_nao_colide
	}

	@Test
	void ca05_7_duplicar_responde_201_com_o_formato_de_agente_e_sem_ferramentas_json() {
		long id = agente("G");
		var r = duplicar(id);
		assertThat(status(r)).isEqualTo(201);
		assertThat(chaves(corpo(r))).containsExactlyInAnyOrder("id", "nome", "system_prompt", "modelo", "ativo", "criado_em",
				"atualizado_em", "ferramentas");
	}
}
