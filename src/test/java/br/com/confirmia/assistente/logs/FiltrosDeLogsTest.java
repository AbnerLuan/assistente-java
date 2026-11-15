package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.nucleo.TesteBase;

/** CA01.3: filtros e paginação de /api/logs. Porta os casos de ca30_7 que cabem no recorte (um por um). */
class FiltrosDeLogsTest extends TesteBase {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final DateTimeFormatter MS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	private List<String> msgs(String... params) {
		return mensagens(pegarComoDono(params));
	}

	private static String seg(int minutos) {
		return t(minutos).format(SEGUNDOS);
	}

	@Test
	void ca01_3_sem_registros_devolve_lista_vazia_e_proximo_nulo() {
		var r = pegarComoDono();
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"itens\":[],\"proximo\":null}");
		semear(momento(0), "INFO", "o", "a b");
		assertThat(msgs("busca", "")).hasSize(1); // vazio = sem filtro
		assertThat(msgs("busca", " ")).hasSize(1); // um espaço casa "a b"
	}

	@Test
	void ca01_3_do_mais_novo_para_o_mais_antigo_com_todos_os_campos() {
		long a = semear(momento(0), "INFO", "x.a", "primeiro", "tb");
		long b = semear(momento(1), "ERROR", "x.b", "segundo");
		var r = pegarComoDono();
		assertThat(ids(r)).containsExactly(b, a);
		var antigo = corpo(r).get("itens").get(1);
		assertThat(antigo.get("id").asLong()).isEqualTo(a);
		assertThat(antigo.get("criado_em").asString()).isEqualTo(momento(0));
		assertThat(antigo.get("nivel").asString()).isEqualTo("INFO");
		assertThat(antigo.get("origem").asString()).isEqualTo("x.a");
		assertThat(antigo.get("mensagem").asString()).isEqualTo("primeiro");
		assertThat(antigo.get("traceback").asString()).isEqualTo("tb");
		assertThat(corpo(r).get("itens").get(0).get("traceback").isNull()).isTrue();
		assertThat(antigo.size()).isEqualTo(6);
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', value = { "INFO;i1,w1,e1,c1,i2,w2,e2,c2", "WARNING;w1,e1,c1,w2,e2,c2", "ERROR;e1,c1,e2,c2" })
	void ca01_3_nivel_minimo_inclui_critical(String minimo, String esperados) {
		String[][] mistos = { { "INFO", "i1" }, { "WARNING", "w1" }, { "ERROR", "e1" }, { "CRITICAL", "c1" },
				{ "INFO", "i2" }, { "WARNING", "w2" }, { "ERROR", "e2" }, { "CRITICAL", "c2" } };
		for (int i = 0; i < mistos.length; i++) {
			semear(momento(i), mistos[i][0], "o", mistos[i][1]);
		}
		var r = pegarComoDono("nivel", minimo);
		assertThat(mensagens(r)).containsExactlyInAnyOrder(esperados.split(","));
		assertThat(ids(r)).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	void ca01_3_origem_e_prefixo_com_underscore_literal() {
		semear(momento(0), "INFO", "modulos.atendimento.envio", "a");
		semear(momento(1), "INFO", "modulos.atendimento", "b");
		semear(momento(2), "INFO", "modulos.agente", "c");
		semear(momento(3), "INFO", "mod_x", "d");
		semear(momento(4), "INFO", "modAx", "e");
		semear(momento(5), "INFO", "xmodulos.atendimento", "f");
		assertThat(msgs("origem", "modulos.atendimento")).containsExactlyInAnyOrder("a", "b");
		assertThat(msgs("origem", "modulos")).containsExactlyInAnyOrder("a", "b", "c");
		assertThat(msgs("origem", "mod_")).containsExactly("d"); // _ não é curinga
		assertThat(msgs("origem", "inexistente")).isEmpty();
	}

	@Test
	void ca01_3_busca_acha_na_mensagem_e_no_traceback_com_curingas_literais() {
		semear(momento(0), "ERROR", "o", "desconto de 50% aplicado");
		semear(momento(1), "ERROR", "o", "desconto de 500 aplicado");
		semear(momento(2), "ERROR", "o", "campo_nome vazio");
		semear(momento(3), "ERROR", "o", "campoXnome vazio");
		semear(momento(4), "ERROR", "o", "caminho C:\\temp\\x");
		semear(momento(5), "ERROR", "o", "caminho C:/temp/x");
		semear(momento(6), "ERROR", "o", "falhou", "Traceback...\nKeyError: 'chave'");
		semear(momento(7), "ERROR", "o", "sem traceback");
		semear(momento(8), "INFO", "o", "emoji \uD83D\uDE80 aqui");
		assertThat(msgs("busca", "50%")).containsExactly("desconto de 50% aplicado");
		assertThat(msgs("busca", "%")).containsExactly("desconto de 50% aplicado");
		assertThat(msgs("busca", "campo_nome")).containsExactly("campo_nome vazio");
		assertThat(msgs("busca", "_")).containsExactly("campo_nome vazio");
		assertThat(msgs("busca", "C:\\temp")).containsExactly("caminho C:\\temp\\x");
		assertThat(msgs("busca", "\\")).containsExactly("caminho C:\\temp\\x");
		assertThat(msgs("busca", "KeyError")).containsExactly("falhou");
		assertThat(msgs("busca", "nao existe")).isEmpty();
		assertThat(msgs("busca", "\uD83D\uDE80")).containsExactly("emoji \uD83D\uDE80 aqui");
		assertThat(msgs("busca", "%%")).isEmpty();
		assertThat(msgs("busca", "x".repeat(200))).isEmpty(); // no limite: aceito
	}

	@Test
	void ca01_3_busca_com_aspas_e_sql_nao_injeta() {
		semear(momento(0), "INFO", "o", "normal");
		for (String busca : new String[] { "' OR '1'='1", "'; DROP TABLE log_servidor; --", "\" OR 1=1 --",
				"%' ESCAPE '\\" }) {
			var r = pegarComoDono("busca", busca);
			assertThat(status(r)).isEqualTo(200);
			assertThat(mensagens(r)).isEmpty();
		}
		assertThat(msgs()).hasSize(1);
	}

	@Test
	void ca01_3_busca_so_espacos_ou_vazia() {
		semear(momento(0), "INFO", "o", "a b");
		assertThat(msgs("busca", "")).hasSize(1);
		assertThat(msgs("busca", " ")).hasSize(1);
	}

	@Test
	void ca01_3_desde_e_ate_com_data_e_hora() {
		for (int m : new int[] { 0, 30, 60, 90, 120 }) {
			semear(momento(m), "INFO", "o", "m" + m);
		}
		assertThat(msgs("desde", seg(30))).containsExactly("m120", "m90", "m60", "m30"); // inclusivo
		assertThat(msgs("ate", seg(60))).containsExactly("m60", "m30", "m0"); // inclusivo
		assertThat(msgs("desde", seg(30), "ate", seg(90))).containsExactly("m90", "m60", "m30");
		assertThat(msgs("desde", seg(121))).isEmpty();
		assertThat(msgs("ate", seg(-1))).isEmpty();
		assertThat(msgs("desde", seg(90), "ate", seg(30))).isEmpty(); // invertido: vazio, não erro
	}

	@Test
	void ca01_3_data_sem_hora_desde_comeca_a_meia_noite_e_ate_vale_o_dia_inteiro() {
		semear(LocalDateTime.of(2026, 10, 9, 23, 59, 59, 999_000_000).format(MS), "INFO", "o", "d9-fim");
		semear(LocalDateTime.of(2026, 10, 10, 0, 0, 0).format(MS), "INFO", "o", "d10-inicio");
		semear(LocalDateTime.of(2026, 10, 10, 23, 59, 59, 999_000_000).format(MS), "INFO", "o", "d10-fim");
		semear(LocalDateTime.of(2026, 10, 11, 0, 0, 0).format(MS), "INFO", "o", "d11-inicio");
		assertThat(msgs("desde", "2026-10-10", "ate", "2026-10-10")).containsExactly("d10-fim", "d10-inicio");
		assertThat(msgs("ate", "2026-10-10")).containsExactly("d10-fim", "d10-inicio", "d9-fim");
		assertThat(msgs("desde", "2026-10-11")).containsExactly("d11-inicio");
		assertThat(msgs("desde", " 2026-10-10 ", "ate", " 2026-10-10 ")).containsExactly("d10-fim", "d10-inicio");
	}

	@Test
	void ca01_3_instante_com_fuso_vira_a_hora_local_do_servidor() {
		for (int m : new int[] { -60, 0, 60 }) {
			semear(momento(m), "INFO", "o", "m" + m);
		}
		// 10:00 locais (-03:00) escritos de três jeitos
		for (String texto : new String[] { "2026-10-12T10:00:00-03:00", "2026-10-12T13:00:00Z", "2026-10-12T13:00:00+00:00",
				"2026-10-12T18:30:00+05:30" }) {
			assertThat(msgs("desde", texto, "ate", texto)).as(texto).containsExactly("m0");
		}
	}

	@Test
	void ca01_3_datas_extremas_validas_nao_quebram() {
		semear(momento(0), "INFO", "o", "m");
		assertThat(status(pegarComoDono("desde", "0001-01-02"))).isEqualTo(200);
		assertThat(msgs("ate", "9999-12-30")).hasSize(1);
		assertThat(msgs("ate", "9999-12-31T23:59:59")).hasSize(1);
	}

	@Test
	void ca01_3_periodo_vazio_nao_consulta_nem_estoura() {
		semear(momento(0), "INFO", "o", "m");
		for (String nivel : new String[] { "INFO", "WARNING", "ERROR" }) {
			var r = pegarComoDono("nivel", nivel, "desde", "2030-01-01", "ate", "2030-01-02");
			assertThat(status(r)).isEqualTo(200);
			assertThat(corpo(r).toString()).isEqualTo("{\"itens\":[],\"proximo\":null}");
		}
	}

	@Test
	void ca01_3_periodo_com_ids_fora_da_ordem_do_tempo_nao_perde_registro() {
		semear(momento(10), "INFO", "o", "tarde-id1");
		semear(momento(0), "INFO", "o", "cedo-id2");
		semear(momento(5), "INFO", "o", "meio-id3");
		semear(momento(20), "INFO", "o", "fim-id4");
		var r = pegarComoDono("desde", seg(5), "ate", seg(10));
		assertThat(mensagens(r)).containsExactlyInAnyOrder("meio-id3", "tarde-id1");
		assertThat(ids(r)).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	void ca01_3_limite_500_e_o_maximo_e_o_padrao_e_200() {
		for (int i = 0; i < 620; i++) {
			semear(momento(0), "INFO", "o", "m" + i);
		}
		assertThat(ids(pegarComoDono("limite", "500"))).hasSize(500);
		assertThat(corpo(pegarComoDono("limite", "500")).get("proximo").isNull()).isFalse();
		var padrao = pegarComoDono();
		assertThat(corpo(padrao).get("itens")).hasSize(200);
		assertThat(corpo(padrao).get("proximo").asLong()).isEqualTo(ids(padrao).getLast());
		assertThat(ids(pegarComoDono("limite", "1"))).hasSize(1);
	}

	@Test
	void ca01_3_proximo_so_vem_quando_ha_mais() {
		for (int i = 0; i < 5; i++) {
			semear(momento(i), "INFO", "o", "m" + i);
		}
		assertThat(corpo(pegarComoDono("limite", "5")).get("proximo").isNull()).isTrue(); // exatamente o que cabe
		assertThat(corpo(pegarComoDono("limite", "6")).get("proximo").isNull()).isTrue();
		assertThat(corpo(pegarComoDono("limite", "4")).get("proximo").isNull()).isFalse();
	}

	@Test
	void ca01_3_antes_de_inexistente_ou_muito_grande_nao_quebra() {
		long id = semear(momento(0), "INFO", "o", "m");
		assertThat(ids(pegarComoDono("antes_de", "1"))).isEmpty();
		assertThat(ids(pegarComoDono("antes_de", String.valueOf(id)))).isEmpty(); // exclusivo
		assertThat(ids(pegarComoDono("antes_de", String.valueOf(id + 1)))).containsExactly(id);
		assertThat(ids(pegarComoDono("antes_de", "9223372036854775807"))).containsExactly(id);
	}

	@ParameterizedTest
	@ValueSource(strings = { "INFO", "WARNING", "ERROR" })
	void ca01_3_paginar_por_antes_de_nao_repete_nem_pula(String nivel) {
		String[] niveis = { "INFO", "WARNING", "ERROR", "CRITICAL" };
		for (int i = 0; i < 60; i++) {
			semear(momento(i), niveis[i % 4], "o", "m" + i);
		}
		var esperado = ids(pegarComoDono("nivel", nivel, "limite", "500"));
		assertThat(esperado).hasSize(switch (nivel) {
			case "INFO" -> 60;
			case "WARNING" -> 45;
			default -> 30;
		});
		for (int limite : new int[] { 1, 7, 50 }) {
			var vistos = new ArrayList<Long>();
			String antes = null;
			for (int volta = 0; volta < 100; volta++) {
				var r = antes == null ? pegarComoDono("nivel", nivel, "limite", "" + limite)
						: pegarComoDono("nivel", nivel, "limite", "" + limite, "antes_de", antes);
				vistos.addAll(ids(r));
				var proximo = corpo(r).get("proximo");
				if (proximo.isNull()) {
					break;
				}
				antes = proximo.asString();
			}
			assertThat(vistos).as("limite " + limite).isEqualTo(esperado); // sem repetir, sem pular, na mesma ordem
		}
	}

	@Test
	void ca01_3_resultado_igual_a_um_filtro_em_java_com_dados_aleatorios() {
		var gerador = new Random(30);
		String[] niveis = { "INFO", "WARNING", "ERROR", "CRITICAL" };
		String[] origens = { "modulos.a", "modulos.b", "main", "numeros", "rotas.x" };
		String[] palavras = { "alfa", "beta", "gama", "50%", "a_b", "erro", "ok" };
		String[] traces = { null, "Traceback KeyError beta", "Traceback ValueError" };
		record Linha(long id, String criado, String nivel, String origem, String mensagem, String traceback) {
		}
		var todos = new ArrayList<Linha>();
		for (int i = 0; i < 400; i++) {
			int a = gerador.nextInt(palavras.length);
			int b = (a + 1 + gerador.nextInt(palavras.length - 1)) % palavras.length;
			String criado = momento(gerador.nextInt(3001));
			String nivel = niveis[gerador.nextInt(4)];
			String origem = origens[gerador.nextInt(origens.length)];
			String trace = traces[gerador.nextInt(3)];
			String mensagem = palavras[a] + " " + palavras[b];
			todos.add(new Linha(semear(criado, nivel, origem, mensagem, trace), criado, nivel, origem, mensagem, trace));
		}
		List<String> ordem = List.of(niveis);
		String[] origensDoFiltro = { null, "modulos", "modulos.a", "main", "zzz" };
		String[] buscas = { null, "alfa", "50%", "a_b", "KeyError", "nada" };
		for (int volta = 0; volta < 60; volta++) {
			String nivel = new String[] { "INFO", "WARNING", "ERROR" }[gerador.nextInt(3)];
			String origem = origensDoFiltro[gerador.nextInt(origensDoFiltro.length)];
			String busca = buscas[gerador.nextInt(buscas.length)];
			String desde = gerador.nextBoolean() ? null : seg(gerador.nextInt(3001));
			String ate = gerador.nextBoolean() ? null : seg(gerador.nextInt(3001));
			int limite = new int[] { 1, 5, 30, 500 }[gerador.nextInt(4)];
			var params = new ArrayList<String>(List.of("nivel", nivel, "limite", "" + limite));
			if (origem != null) {
				params.addAll(List.of("origem", origem));
			}
			if (busca != null) {
				params.addAll(List.of("busca", busca));
			}
			if (desde != null) {
				params.addAll(List.of("desde", desde));
			}
			if (ate != null) {
				params.addAll(List.of("ate", ate));
			}
			var esperado = todos.stream()
				.filter(x -> ordem.indexOf(x.nivel()) >= ordem.indexOf(nivel))
				.filter(x -> origem == null || x.origem().startsWith(origem))
				.filter(x -> busca == null || x.mensagem().contains(busca)
						|| (x.traceback() != null && x.traceback().contains(busca)))
				.filter(x -> desde == null || x.criado().compareTo(desde + ".000") >= 0)
				.filter(x -> ate == null || x.criado().compareTo(ate + ".000") <= 0)
				.sorted((x, y) -> Long.compare(y.id(), x.id()))
				.map(Linha::id)
				.toList();
			var vistos = new ArrayList<Long>();
			String antes = null;
			for (int pagina = 0; pagina < 500; pagina++) {
				var pedido = new ArrayList<>(params);
				if (antes != null) {
					pedido.addAll(List.of("antes_de", antes));
				}
				var r = pegarComoDono(pedido.toArray(String[]::new));
				assertThat(status(r)).as(params.toString()).isEqualTo(200);
				vistos.addAll(ids(r));
				var proximo = corpo(r).get("proximo");
				if (proximo.isNull()) {
					break;
				}
				antes = proximo.asString();
			}
			assertThat(vistos).as(params.toString()).isEqualTo(esperado);
		}
	}

	@Test
	void ca01_3_resposta_traz_mensagem_e_traceback_inteiros() {
		semear(momento(0), "ERROR", "o", "m".repeat(8192), "t".repeat(32768));
		var item = corpo(pegarComoDono()).get("itens").get(0);
		assertThat(item.get("mensagem").asString()).hasSize(8192);
		assertThat(item.get("traceback").asString()).hasSize(32768);
	}

	@Test
	void ca01_3_unicode_volta_inteiro() {
		String texto = "ação \uD83D\uDE80 日本語";
		semear(momento(0), "INFO", "o", texto, "tb \u202e rtl");
		var r = pegarComoDono();
		assertThat(r.getResponse().getContentType()).startsWith("application/json");
		var item = corpo(r).get("itens").get(0);
		assertThat(item.get("mensagem").asString()).isEqualTo(texto);
		assertThat(item.get("traceback").asString()).isEqualTo("tb \u202e rtl");
	}

	@Test
	void ca01_3_parametro_desconhecido_e_ignorado_e_repetido_vale_o_ultimo() {
		semear(momento(0), "INFO", "o", "m");
		assertThat(status(pegarComoDono("foo", "bar"))).isEqualTo(200);
		// FastAPI: a última ocorrência vale
		var r = chamar(pedido("/api/logs", tokenDoDono()).param("nivel", "INFO", "ERROR"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(ids(r)).isEmpty();
	}

	// --- casos de quebra da spec ---

	@Test
	void ca01_3_quebra_busca_com_unicode_e_nul_nao_da_500() {
		semear(momento(0), "INFO", "o", "normal");
		for (String busca : new String[] { "\u0000", "a\u0000b", "\u202e", "\uD800", "á", "日本" }) {
			int s = status(pegarComoDono("busca", busca));
			assertThat(s).as(busca).isIn(200, 422);
		}
		// NUL: o texto não pode truncar e casar tudo
		assertThat(msgs("busca", "a\u0000b")).isEmpty();
	}

	@Test
	void ca01_3_quebra_busca_com_bytes_invalidos_na_url_nao_da_500() {
		semear(momento(0), "INFO", "o", "normal");
		for (String bruto : new String[] { "%00", "%ED%A0%80", "%FF%FE", "a%00b" }) {
			var r = chamar(MockMvcRequestBuilders_get("/api/logs?busca=" + bruto, tokenDoDono()));
			assertThat(status(r)).as(bruto).isIn(200, 422);
		}
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder MockMvcRequestBuilders_get(
			String uriBruta, String token) {
		return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(java.net.URI.create(uriBruta))
			.header("Authorization", "Bearer " + token);
	}

	@Test
	void ca01_3_quebra_percentual_e_underscore_literais_na_busca_e_na_origem() {
		semear(momento(0), "INFO", "a_b.c", "100% pronto");
		semear(momento(1), "INFO", "aXb.c", "1000 pronto");
		semear(momento(2), "INFO", "a%b.c", "x_y");
		semear(momento(3), "INFO", "aab.c", "xzy");
		assertThat(msgs("origem", "a_b")).containsExactly("100% pronto");
		// % não é permitido na origem: 422
		assertThat(status(pegarComoDono("origem", "a%b"))).isEqualTo(422);
		assertThat(msgs("busca", "x_y")).containsExactly("x_y");
		assertThat(msgs("busca", "100%")).containsExactly("100% pronto");
	}

	@Test
	void ca01_3_quebra_500_registros_com_o_mesmo_criado_em_paginam_sem_repetir_nem_pular() {
		var todos = new ArrayList<Long>();
		for (int i = 0; i < 500; i++) {
			todos.add(semear(momento(0), "INFO", "o", "m" + i));
		}
		var esperado = new ArrayList<>(todos);
		java.util.Collections.reverse(esperado);
		var vistos = new ArrayList<Long>();
		String antes = null;
		for (int pagina = 0; pagina < 50; pagina++) {
			var r = antes == null ? pegarComoDono("limite", "37") : pegarComoDono("limite", "37", "antes_de", antes);
			vistos.addAll(ids(r));
			var proximo = corpo(r).get("proximo");
			if (proximo.isNull()) {
				break;
			}
			antes = proximo.asString();
		}
		assertThat(vistos).isEqualTo(esperado);
		// o mesmo instante como período: todos
		assertThat(ids(pegarComoDono("desde", momento(0), "ate", momento(0), "limite", "500"))).hasSize(500);
	}

	@Test
	void ca01_3_quebra_antes_de_no_maior_integer_do_sqlite() {
		long id = semear(momento(0), "INFO", "o", "m");
		assertThat(ids(pegarComoDono("antes_de", "9223372036854775807"))).containsExactly(id);
		assertThat(status(pegarComoDono("antes_de", "9223372036854775808"))).isEqualTo(422);
		// um registro com id enorme também volta (ids são INTEGER de 64 bits)
		jdbc.sql("INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem) VALUES (9223372036854775806, ?, "
				+ "'INFO', 'o', 'enorme')").param(momento(1)).update();
		var r = pegarComoDono("antes_de", "9223372036854775807");
		assertThat(ids(r)).containsExactly(9223372036854775806L, id);
		assertThat(ids(pegarComoDono("antes_de", "9223372036854775806"))).containsExactly(id);
	}

	@Test
	void ca01_3_quebra_traceback_nulo_e_busca_so_na_mensagem() {
		semear(momento(0), "INFO", "o", "sem trace", null);
		assertThat(msgs("busca", "trace")).containsExactly("sem trace");
		assertThat(msgs("busca", "null")).isEmpty();
	}
}
