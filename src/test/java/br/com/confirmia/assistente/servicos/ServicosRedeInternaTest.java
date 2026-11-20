package br.com.confirmia.assistente.servicos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.painel.BaseDePainel;

/**
 * CA05.10 (D7): o campo {@code permite_rede_interna} do serviço. Só a sessão do dono liga; o usuário com {@code editar}
 * que manda o campo não altera; quem troca a URL e não é o dono faz o campo voltar a 0; os bools saem como bool.
 * Portado de test_spec41_rede_segura.py (CA41.8).
 *
 * <p>
 * Regra do Python (rotas.py:1288-1296), que vale para o PUT: sessão do dono com o campo (não nulo) manda; senão, se a URL
 * mudou (comparação do texto como veio), o campo vai a 0; senão, mantém. Note que isto inclui o dono que troca a URL
 * SEM mandar o campo (também zera): a spec diz "sessão que não é do dono", o Python zera nos dois casos.
 */
class ServicosRedeInternaTest extends BaseDePainel {

	private static final String URL = "http://10.0.0.5/hook";

	private String editor() {
		return usuario("editor-" + System.nanoTime(), Map.of("servicos", "editar"));
	}

	private static Map<String, Object> corpo(String nome, String url, Object... pares) {
		var m = new LinkedHashMap<String, Object>();
		m.put("nome", nome);
		m.put("webhook_url", url);
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	private long flag(long id) {
		return (Long) linhaDoServico(id).get("permite_rede_interna");
	}

	private MvcResult criar(String token, Map<String, Object> corpo) {
		return post("/api/servicos", token, corpo);
	}

	private MvcResult editar(long id, String token, Map<String, Object> corpo) {
		return put("/api/servicos/" + id, token, corpo);
	}

	// --- criar ---

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	@NullSource
	void ca05_10_usuario_cria_e_o_valor_enviado_e_ignorado(Boolean valor) {
		var r = criar(editor(), corpo("Novo", URL, "permite_rede_interna", valor));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(flag(inteiro(r, "id"))).isZero();
		assertThat(corpo(r).get("permite_rede_interna").isBoolean()).isTrue();
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isFalse();
		// port: test_ca41_8_usuario_cria_e_o_valor_enviado_e_ignorado
	}

	@Test
	void ca05_10_usuario_cria_sem_o_campo_e_fica_falso() {
		var r = criar(editor(), corpo("Novo", URL));
		assertThat(status(r)).isEqualTo(201);
		assertThat(flag(inteiro(r, "id"))).isZero();
	}

	@Test
	void ca05_10_dono_cria_ligado_e_o_bool_sai_como_true() {
		var r = criar(tokenDoDono(), corpo("Novo", URL, "permite_rede_interna", true));
		assertThat(status(r)).isEqualTo(201);
		assertThat(flag(inteiro(r, "id"))).isEqualTo(1);
		assertThat(corpo(r).get("permite_rede_interna").isBoolean()).isTrue();
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isTrue();
	}

	@Test
	void ca05_10_dono_cria_sem_o_campo_ou_com_nulo_ou_falso_e_fica_desligado() {
		for (Object valor : new Object[] { "omitido", null, false }) {
			var corpo = "omitido".equals(valor) ? corpo("N-" + System.nanoTime(), URL)
					: corpo("N-" + System.nanoTime(), URL, "permite_rede_interna", valor);
			var r = criar(tokenDoDono(), corpo);
			assertThat(status(r)).isEqualTo(201);
			assertThat(flag(inteiro(r, "id"))).isZero();
		}
	}

	// --- editar: o usuário ---

	@Test
	void ca05_10_usuario_edita_e_nao_liga() {
		long id = servico("s1", URL, "{}", 1, 0);
		var r = editar(id, editor(), corpo("s1", URL, "permite_rede_interna", true));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(flag(id)).isZero();
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isFalse();
		// port: test_ca41_8_usuario_edita_e_nao_liga
	}

	@ParameterizedTest
	@ValueSource(strings = { "falso", "nulo", "omitido" })
	void ca05_10_usuario_edita_sem_mudar_a_url_e_nao_desliga_o_que_o_dono_ligou(String enviado) {
		long id = servico("s2", URL, "{}", 1, 1);
		var corpo = switch (enviado) {
			case "falso" -> corpo("s2", URL, "permite_rede_interna", false);
			case "nulo" -> corpo("s2", URL, "permite_rede_interna", null);
			default -> corpo("s2", URL);
		};
		var r = editar(id, editor(), corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(flag(id)).isEqualTo(1);
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isTrue();
		// port: test_ca41_8_usuario_edita_e_nao_desliga_o_que_o_dono_ligou
	}

	@Test
	void ca05_10_usuario_que_troca_a_url_derruba_a_liberacao_do_dono() {
		long id = servico("s5", URL, "{}", 1, 1);
		var r = editar(id, editor(), corpo("s5", "http://169.254.169.254/x"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(flag(id)).isZero();
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isFalse();
		// port: test_ca41_8_usuario_que_troca_o_endereco_derruba_a_liberacao_do_dono
	}

	@Test
	void ca05_10_usuario_que_troca_a_url_e_manda_true_tambem_zera() {
		long id = servico("s5", URL, "{}", 1, 1);
		editar(id, editor(), corpo("s5", "http://169.254.169.254/x", "permite_rede_interna", true));
		assertThat(flag(id)).isZero();
	}

	@Test
	void ca05_10_o_que_conta_como_troca_de_url_e_o_texto_diferente() {
		long id = servico("s6", URL, "{}", 1, 1);
		editar(id, editor(), corpo("s6", URL + "/")); // só uma barra a mais já é outra URL
		assertThat(flag(id)).isZero();
		long outro = servico("s7", URL, "{}", 1, 1);
		editar(outro, editor(), corpo("renomeado", URL)); // trocar só o nome não mexe
		assertThat(flag(outro)).isEqualTo(1);
	}

	// --- editar: o dono ---

	@Test
	void ca05_10_dono_liga_desliga_e_mantem() {
		long id = servico("s8", URL, "{}", 1, 0);
		var r = editar(id, tokenDoDono(), corpo("s8", URL, "permite_rede_interna", true));
		assertThat(flag(id)).isEqualTo(1);
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isTrue();
		// sem o campo (ou nulo), com a mesma URL, mantém
		editar(id, tokenDoDono(), corpo("s8", URL));
		assertThat(flag(id)).isEqualTo(1);
		editar(id, tokenDoDono(), corpo("s8", URL, "permite_rede_interna", null));
		assertThat(flag(id)).isEqualTo(1);
		// falso desliga
		r = editar(id, tokenDoDono(), corpo("s8", URL, "permite_rede_interna", false));
		assertThat(status(r)).isEqualTo(200);
		assertThat(flag(id)).isZero();
		assertThat(corpo(r).get("permite_rede_interna").asBoolean()).isFalse();
		// port: test_ca41_8_dono_cria_liga_e_desliga
	}

	@Test
	void ca05_10_dono_que_troca_a_url_e_manda_o_campo_mantem_a_liberacao() {
		long id = servico("s6", URL, "{}", 1, 1);
		var r = editar(id, tokenDoDono(), corpo("s6", "http://10.0.0.6/hook", "permite_rede_interna", true));
		assertThat(status(r)).isEqualTo(200);
		assertThat(flag(id)).isEqualTo(1);
		// port: test_ca41_8_dono_que_troca_o_endereco_e_manda_o_campo_mantem_a_liberacao
	}

	@Test
	void ca05_10_dono_que_troca_a_url_sem_mandar_o_campo_zera_como_o_python() {
		long id = servico("s6", URL, "{}", 1, 1);
		editar(id, tokenDoDono(), corpo("s6", "http://10.0.0.6/hook"));
		assertThat(flag(id)).as("rotas.py:1291: o elif vale para o dono que não mandou o campo").isZero();
		long outro = servico("s9", URL, "{}", 1, 1);
		editar(outro, tokenDoDono(), corpo("s9", "http://10.0.0.6/hook", "permite_rede_interna", null));
		assertThat(flag(outro)).isZero();
	}

	// --- tipo errado e leitura ---

	@ParameterizedTest
	@ValueSource(strings = { "\"talvez\"", "[1]", "{\"a\": 1}", "7" })
	void ca05_10_valor_de_tipo_errado_da_422_bool_parsing_e_nao_grava(String bruto) {
		var r = json("POST", "/api/servicos", tokenDoDono(),
				"{\"nome\": \"N\", \"webhook_url\": \"" + URL + "\", \"permite_rede_interna\": " + bruto + "}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(erros(r)).hasSize(1);
		assertThat(erros(r).getFirst().loc()).containsExactly("body", "permite_rede_interna");
		assertThat(contarServicos()).isZero();
		// port: test_ca41_8_valor_de_tipo_errado_da_422
	}

	@Test
	void ca05_10_quem_so_ve_enxerga_o_campo_na_lista_e_no_detalhe_como_bool() {
		long id = servico("s4", URL, "{}", 1, 1);
		String ver = usuario("leitor", Map.of("servicos", "ver"));
		var lista = corpo(obter("/api/servicos", ver));
		assertThat(lista.get(0).get("permite_rede_interna").isBoolean()).isTrue();
		assertThat(lista.get(0).get("permite_rede_interna").asBoolean()).isTrue();
		assertThat(corpo(obter("/api/servicos/" + id, ver)).get("permite_rede_interna").asBoolean()).isTrue();
		// port: test_ca41_8_listagem_e_detalhe_mostram_o_campo_a_quem_so_ve
	}

	@Test
	void ca05_10_quem_so_ve_nao_cria_e_nao_liga_nada() {
		String ver = usuario("leitor", Map.of("servicos", "ver"));
		espera(criar(ver, corpo("Novo", URL, "permite_rede_interna", true)), 403, "servicos");
		assertThat(contarServicos()).isZero();
		// port: test_ca41_8_quem_so_ve_nao_cria_nem_testa
	}

	@Test
	void ca05_10_sessao_de_usuario_com_versao_velha_nao_muda_nada() {
		long uid = criarUsuario("velho", Map.of("servicos", "editar"), 2, 1, 0);
		var r = criar(tokenDoUsuario(uid, 1), corpo("Novo", URL, "permite_rede_interna", true));
		assertThat(status(r)).isEqualTo(401);
		assertThat(contarServicos()).isZero();
		// port: test_ca41_8_usuario_com_versao_de_sessao_velha_nao_muda_nada
	}

	@Test
	void ca05_10_token_admin_com_assinatura_errada_nao_passa() {
		String falso = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(java.time.Duration.ofHours(1))),
				"outro-segredo-qualquer-com-mais-de-32-caracteres");
		var r = criar(falso, corpo("Novo", URL, "permite_rede_interna", true));
		assertThat(status(r)).isEqualTo(401);
		assertThat(contarServicos()).isZero();
		// port: test_ca41_8_token_admin_com_assinatura_errada_nao_passa
	}

	@Test
	void ca05_10_o_campo_do_dono_sobrevive_a_edicao_do_usuario_que_nao_mexe_na_url_e_o_valor_enviado_nao_vaza_na_auditoria() {
		long id = servico("s2", URL, "{}", 1, 1);
		assertThat(status(editar(id, editor(), corpo("s2", URL, "permite_rede_interna", false)))).isEqualTo(200);
		assertThat(flag(id)).isEqualTo(1);
		assertThat(auditoriaTodas()).hasSize(1);
		assertThat(auditoriaTodas().toString()).doesNotContain("permite_rede_interna");
	}
}
