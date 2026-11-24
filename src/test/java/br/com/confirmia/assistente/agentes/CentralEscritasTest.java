package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * CA11a.11 (D7, D12): as cinco escritas (lancar, peso, refeicao, treino, estudo) mandam só os campos da lista de cada uma, na ordem
 * dos argumentos do modelo, com o tipo JSON preservado; campo fora da lista dá {@code Campos que a Central não aceita aqui} sem
 * rede; {@code null} e texto só de espaço somem do corpo. Os 42 casos vêm da tabela gerada no Python 3.13 (corpo em bytes, caminho
 * e mensagens de erro).
 */
@Timeout(300)
class CentralEscritasTest extends BaseDaCentral {

	static Stream<Arguments> escritas() {
		return CasosDoPython.casos("escritas");
	}

	// port: test_campo_fora_do_schema_e_recusado_sem_rede, test_valores_normalizados_chegam_no_corpo, test_unicode_e_texto_enorme_no_corpo
	@ParameterizedTest(name = "{0}")
	@MethodSource("escritas")
	void ca11a_11_corpo_e_erro_batem_com_o_python(String rotulo, JsonNode caso) throws Exception {
		String nome = caso.get("ferramenta").asString();
		var a = CasosDoPython.argumentos(caso.get("args"));
		if (!caso.get("erro").isNull()) {
			Exception e = falha(nome, a);
			assertThat(e.getMessage()).isEqualTo(caso.get("erro").asString());
			semPedidos();
			return;
		}
		exec(nome, a);
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.alvo()).isEqualTo(PREFIXO + caso.get("caminho").asString());
		assertThat(p.texto()).isEqualTo(caso.get("corpo_json").asString());
	}

	static Stream<String> escritasDaLista() {
		return ESCRITAS.stream();
	}

	// port: test_campo_fora_do_schema_e_recusado_sem_rede
	@ParameterizedTest
	@MethodSource("escritasDaLista")
	void ca11a_11_campo_fora_da_lista_da_ferramenta_e_recusado_ordenado_e_sem_rede(String nome) {
		var a = com(args(nome), "id", 99, "usuario", OUTRO);
		assertThat(falha(nome, a).getMessage()).isEqualTo("Campos que a Central não aceita aqui: id, usuario.");
		semPedidos();
	}

	@Test
	void ca11a_11_cada_escrita_aceita_so_os_campos_da_propria_lista() throws Exception {
		var campos = java.util.Map.of("central_lancar",
				java.util.List.of("tipo", "valor", "categoria", "conta", "descricao", "data", "formaPagamento", "banco", "obs"),
				"central_peso", java.util.List.of("pesoKg", "cinturaCm", "data", "obs"),
				"central_refeicao", java.util.List.of("kcal", "descricao", "seguiuDieta", "data"),
				"central_treino", java.util.List.of("modalidade", "duracaoMin", "distanciaKm", "grupoMuscular", "kcalGastas", "data", "obs"),
				"central_estudo", java.util.List.of("assunto", "minutos", "data", "obs"));
		var todos = java.util.List.of("tipo", "valor", "categoria", "conta", "descricao", "data", "formaPagamento", "banco", "obs", "pesoKg", "cinturaCm",
				"kcal", "seguiuDieta", "modalidade", "duracaoMin", "distanciaKm", "grupoMuscular", "kcalGastas", "assunto", "minutos");
		for (String nome : ESCRITAS) {
			for (String campo : todos) {
				central.zerar();
				var a = entrada(campo, "1");
				if (campos.get(nome).contains(campo)) {
					exec(nome, a);
					assertThat(central.pedidos()).as(nome + "." + campo).hasSize(1);
				}
				else {
					assertThat(falha(nome, a).getMessage()).as(nome + "." + campo).isEqualTo("Campos que a Central não aceita aqui: " + campo + ".");
					semPedidos();
				}
			}
		}
	}

	// port: test_escopo_invalido_recusado_sem_rede
	@Test
	void ca11a_11_escopo_invalido_do_resumo_e_recusado_sem_rede() {
		var invalidos = new java.util.ArrayList<Object>(java.util.Arrays.asList("x", "", null, "TUDO", java.util.List.of("tudo"), 1, true, "tudo "));
		for (Object escopo : invalidos) {
			var a = entrada();
			a.put("escopo", escopo);
			assertThat(falha("central_resumo", a).getMessage()).as(String.valueOf(escopo)).isEqualTo("Escopo inválido: use financas, saude, tudo.");
		}
		semPedidos();
	}

	// port: test_leitura_nao_consome_chave_mas_campos_nulos_somem
	@Test
	void ca11a_11_leitura_nao_consome_chave_e_campo_nulo_some_do_corpo() {
		String m = mid("L");
		emTurno(m, () -> exec("central_resumo", entrada("escopo", "financas", "data", "2026-10-12")),
				() -> exec("central_lancar", entrada("tipo", "DESPESA", "valor", "1", "categoria", null)));
		assertThat(pedido(0).alvo()).isEqualTo(PREFIXO + "/resumo?escopo=financas&data=2026-10-12");
		assertThat(pedido(1).chave()).isEqualTo(m + ":1");
		assertThat(pedido(1).texto()).isEqualTo("{\"tipo\":\"DESPESA\",\"valor\":\"1\"}");
	}

	@Test
	void ca11a_11_campo_vazio_ou_so_de_espaco_some_e_zero_e_falso_continuam() throws Exception {
		exec("central_refeicao", entrada("kcal", 0, "seguiuDieta", false, "descricao", "   ", "data", ""));
		assertThat(primeiroPedido().texto()).isEqualTo("{\"kcal\":0,\"seguiuDieta\":false}");
	}

	@Test
	void ca11a_11_texto_grande_com_emoji_chega_igual_e_as_chaves_do_corpo_seguem_a_ordem_do_modelo() throws Exception {
		String desc = "😀".repeat(20_000);
		exec("central_estudo", entrada("minutos", 5, "obs", desc, "assunto", "x"));
		JsonNode corpo = primeiroPedido().json();
		assertThat(corpo.get("obs").asString()).isEqualTo(desc);
		var chaves = new java.util.ArrayList<String>();
		corpo.propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("minutos", "obs", "assunto");
	}

	@Test
	void ca11a_11_corpo_vazio_quando_tudo_some_vai_como_objeto_vazio() throws Exception {
		exec("central_lancar", entrada("obs", null, "descricao", " "));
		assertThat(primeiroPedido().texto()).isEqualTo("{}");
		assertThat(primeiroPedido().header("content-type")).isEqualTo("application/json");
	}
}
