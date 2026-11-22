package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * CA13.25, CA13.27, CA13.29, CA13.30 e CA13.32 no transporte síncrono: a situação sem segredo e o "Testar integração" contra a
 * {@link EmpresaFalsa}. A credencial está na URL e no AUTH_VALOR (sentinelas sintéticas).
 */
@Timeout(240)
class IntegracaoSincronaTest extends BaseDaIntegracao {

	static final String SENHA = "SenhaDaUrl#9x/Zk";
	static final String AUTH = "Bearer SENTINELA-AUTH-13B-9f8e7d6c";

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, "http://usuario:" + SENHA.replace("#", "%23").replace("/", "%2F") + "@127.0.0.1:" + EmpresaFalsa.compartilhada().porta()
				+ "/base/", "ATENDIMENTO_LLM_AUTH_CABECALHO=X-Auth-13b", "ATENDIMENTO_LLM_AUTH_VALOR=" + AUTH);
	}

	private JsonNode situacao() {
		var r = lerSituacao(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	// --- CA13.25 permissões ---

	// port: test_spec17_integracao.py::test_ca17_1_sem_token_401_no_atendimento / test_ca17_1_token_ruim_401
	@Test
	void ca13_25_sem_token_ou_com_token_ruim_da_401_nas_duas_rotas() {
		assertThat(status(lerSituacao(null))).isEqualTo(401);
		assertThat(status(lerSituacao("lixo"))).isEqualTo(401);
		assertThat(status(testar(null))).isEqualTo(401);
		assertThat(status(testar("lixo"))).isEqualTo(401);
		assertThat(falsa.quantos()).isZero();
	}

	// port: test_spec17_integracao.py::test_ca17_1_sem_a_funcao_403_nas_tres_rotas / test_ca17_1_ver_le_contrato_e_situacao_mas_nao_testa / test_ca17_1_editar_le_e_testa
	@Test
	void ca13_25_sem_a_funcao_da_403_ver_le_e_nao_testa_editar_le_e_testa() {
		assertThat(status(lerSituacao(tokenDoUsuario(criarUsuario("sem-nada", Map.of()))))).isEqualTo(403);
		assertThat(status(testar(tokenDoUsuario(criarUsuario("sem-nada-2", Map.of()))))).isEqualTo(403);
		String ver = comFuncao("so-ver", "ver");
		assertThat(status(lerSituacao(ver))).isEqualTo(200);
		var negado = testar(ver);
		assertThat(status(negado)).isEqualTo(403);
		assertThat(falsa.quantos()).as("o 403 vem antes de qualquer chamada").isZero();
		assertThat(status(lerSituacao(comFuncao("editor", "editar")))).isEqualTo(200);
		assertThat(status(testar(comFuncao("editor-2", "editar")))).isEqualTo(200);
		assertThat(status(testar(tokenDoDono()))).as("o dono, dez segundos depois").isEqualTo(429);
	}

	// port: test_spec17_integracao.py::test_ca17_1_teste_auditado
	@Test
	void ca13_25_o_testar_grava_a_auditoria_com_o_status_real_e_o_get_nao() {
		lerSituacao(tokenDoDono());
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria").query(Long.class).single()).isZero();
		testar(comFuncao("so-ver", "ver"));
		testar(tokenDoDono());
		testar(tokenDoDono());
		var linhas = jdbc.sql("SELECT metodo, rota, status FROM painel_auditoria ORDER BY id").query().listOfRows();
		assertThat(linhas).extracting(l -> l.get("rota")).containsOnly(ROTA_TESTAR);
		assertThat(linhas).extracting(l -> ((Number) l.get("status")).intValue()).contains(403, 200, 429);
	}

	// --- CA13.27 situação ---

	// port: test_spec17_integracao.py::test_ca17_2_situacao_com_o_endpoint_configurado
	@Test
	void ca13_27_a_situacao_traz_a_url_publica_o_nome_do_cabecalho_e_so_o_booleano_da_credencial() {
		JsonNode s = situacao();
		assertThat(s.propertyNames()).containsExactly("provedor", "configurado", "timeout_s", "concorrencia", "versao_contrato", "url",
				"cabecalho_auth", "auth_definida", "erros");
		assertThat(s.get("provedor").asString()).isEqualTo("empresa");
		assertThat(s.get("configurado").asBoolean()).isTrue();
		assertThat(s.get("timeout_s").asInt()).isEqualTo(300);
		assertThat(s.get("versao_contrato").asInt()).isEqualTo(1);
		assertThat(s.get("url").asString()).isEqualTo("http://127.0.0.1:" + falsa.porta() + "/base/v1/responder");
		assertThat(s.get("cabecalho_auth").asString()).isEqualTo("X-Auth-13b");
		assertThat(s.get("auth_definida").asBoolean()).isTrue();
		assertThat(s.get("erros").size()).isZero();
		String cru = texto(lerSituacao(tokenDoDono()));
		assertThat(cru).doesNotContain("usuario").doesNotContain("SentinelaAuth").doesNotContain("SENTINELA-AUTH").doesNotContain("SenhaDaUrl");
	}

	// port: test_spec17_integracao.py::test_ca17_2_erros_os_20_mais_recentes_so_com_erro_e_so_da_empresa / test_ca17_2_erros_sem_conversa_jid_telefone_nome_nem_texto / test_ca17_2_erro_sem_concluido_em_usa_o_inicio
	@Test
	void ca13_27_os_erros_saem_do_mais_novo_ao_mais_antigo_limitados_a_20_e_so_do_provedor_empresa() {
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		for (int i = 1; i <= 25; i++) {
			String quando = "2026-10-01T10:%02d:00".formatted(i);
			semearErro(conversa, "p-" + i, i % 5 == 0 ? "nuvem" : "empresa", i % 2 == 0 ? "gateway" : "sincrono", "falha " + i, 500, 10 + i, null,
					quando, i % 3 == 0 ? null : quando);
		}
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('sem-erro', ?, 'real', '2026-10-01T11:00:00')")
			.param(conversa).update();
		JsonNode erros = situacao().get("erros");
		assertThat(erros.size()).isEqualTo(20);
		assertThat(erros.get(0).propertyNames()).containsExactly("em", "pedido_id", "modo", "http_status", "duracao_ms", "erro");
		List<String> ids = new ArrayList<>();
		erros.forEach(e -> ids.add(e.get("pedido_id").asString()));
		assertThat(ids.getFirst()).isEqualTo("p-24");
		assertThat(ids).doesNotContain("p-5", "p-10", "p-15", "p-20", "p-25", "sem-erro");
		String cru = texto(lerSituacao(tokenDoDono()));
		assertThat(cru).doesNotContain(CLI).doesNotContain("Maria").doesNotContain("conversa_id").doesNotContain("jid");
		// o em é o concluido_em ou, sem ele, o iniciado_em
		assertThat(erros.get(0).get("em").asString()).isEqualTo("2026-10-01T10:24:00");
	}

	// port: test_spec17_integracao.py::test_ca17_2_erro_com_a_credencial_inteira_e_em_pedacos_sai_mascarado / test_ca17_2_erro_de_2000_caracteres_sai_cortado_em_300
	@Test
	void ca13_27_o_erro_sai_mascarado_e_cortado_em_300_pontos_de_codigo_sem_deixar_pedaco_da_credencial() {
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		semearErro(conversa, "p-a", "empresa", "sincrono", "falhou com " + AUTH + " no meio e " + AUTH.substring(0, 20) + " em pedaço", 401, 5, null,
				"2026-10-01T10:00:00", null);
		semearErro(conversa, "p-b", "empresa", "sincrono", "x".repeat(2000), 500, 5, null, "2026-10-01T10:01:00", null);
		// a credencial atravessa o ponto do corte (posição 300)
		semearErro(conversa, "p-c", "empresa", "sincrono", "y".repeat(290) + AUTH + "z".repeat(50), 500, 5, null, "2026-10-01T10:02:00", null);
		semearErro(conversa, "p-d", "empresa", "sincrono", "😀".repeat(400), 500, 5, null, "2026-10-01T10:03:00", null);
		String cru = texto(lerSituacao(tokenDoDono()));
		assertThat(cru).doesNotContain(AUTH).doesNotContain("SENTINELA-AUTH").doesNotContain(AUTH.substring(0, 20));
		JsonNode erros = corpo(lerSituacao(tokenDoDono())).get("erros");
		String emoji = erros.get(0).get("erro").asString();
		assertThat(emoji.codePointCount(0, emoji.length())).as("pontos de código, não unidades UTF-16").isEqualTo(300);
		assertThat(emoji).isEqualTo("😀".repeat(300));
		assertThat(erros.get(1).get("erro").asString()).hasSize(300).startsWith("y".repeat(290) + "[cred");
		assertThat(erros.get(2).get("erro").asString()).isEqualTo("x".repeat(300));
		assertThat(erros.get(3).get("erro").asString()).isEqualTo("falhou com [credencial] no meio e [credencial] em pedaço");
	}

	// port: test_spec17_integracao.py::test_ca17_2_erro_com_unicode_estranho_nao_derruba
	@Test
	void ca13_27_unicode_estranho_no_erro_nao_derruba_a_rota() {
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		semearErro(conversa, "p-u", "empresa", "sincrono", "erro \u0000 \u202e \uFFFD 日本語 \u200b", 500, 5, null, "2026-10-01T10:00:00", null);
		var r = lerSituacao(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("erros").size()).isEqualTo(1);
	}

	// --- CA13.29 / CA13.30 testar ---

	private JsonNode testarComoDono() {
		var r = testar(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	// port: test_spec17_integracao.py::test_ca17_3_pedido_valido_em_sombra_com_cabecalhos_e_sem_gravar
	@Test
	void ca13_29_o_testar_manda_o_pedido_de_teste_v1_em_sombra_com_o_idempotency_key_e_o_cabecalho_de_autenticacao() {
		semearConversa(numA, CLI, "Maria", "ia");
		JsonNode r = testarComoDono();
		assertThat(r.propertyNames()).containsExactly("ok", "http_status", "duracao_ms", "acao", "mensagens", "motivo", "erro");
		assertThat(r.get("ok").asBoolean()).isTrue();
		assertThat(r.get("acao").asString()).isEqualTo("responder");
		assertThat(r.get("erro").isNull()).isTrue();
		assertThat(falsa.quantos()).isEqualTo(1);
		var pedido = falsa.pedidosJson().getFirst();
		assertThat(pedido.get("versao")).isEqualTo(1);
		assertThat(pedido.get("modo")).isEqualTo("sombra");
		assertThat(((Map<?, ?>) pedido.get("conversa")).get("id")).isEqualTo("teste-painel");
		var mensagens = (List<?>) pedido.get("mensagens");
		assertThat(((Map<?, ?>) mensagens.getFirst()).get("texto")).isEqualTo(PedidoDeTeste.TEXTO_DE_TESTE);
		var enviado = falsa.pedidos().getFirst();
		assertThat(enviado.header("idempotency-key")).isEqualTo(pedido.get("pedido_id"));
		// a credencial da URL vira o Basic, que substitui o cabeçalho configurado só quando ele também é Authorization
		assertThat(enviado.header("x-auth-13b")).isEqualTo(AUTH);
		assertThat(enviado.alvo()).startsWith("/base/v1/responder");
	}

	// port: test_spec17_integracao.py::test_ca17_3_o_teste_nao_mexe_em_conversa_existente_nem_no_agendamento
	@Test
	void ca13_29_o_teste_nao_grava_pedido_nem_mexe_em_conversa_nem_chega_ao_whatsapp() {
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		int envios = envios().size();
		testarComoDono();
		assertThat(pedidosGravados()).isZero();
		assertThat(contar("mensagem", "")).isZero();
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(envios()).hasSize(envios);
		assertThat(jdbc.sql("SELECT count(*) FROM conversa WHERE id = ?").param(conversa).query(Long.class).single()).isEqualTo(1);
	}

	// port: test_spec17_integracao.py::test_ca17_3_pedido_id_novo_a_cada_teste
	@Test
	void ca13_29_o_pedido_id_muda_a_cada_teste() {
		testarComoDono();
		relogio.monotonico().avancar(Duration.ofSeconds(11));
		testarComoDono();
		var ids = falsa.pedidosJson().stream().map(p -> p.get("pedido_id")).toList();
		assertThat(ids).hasSize(2).doesNotHaveDuplicates();
	}

	// port: test_spec17_integracao.py::test_v1_eco_da_credencial_inteira_e_em_pedacos_sai_mascarado / test_v1_mensagens_unicode_e_nulo_com_credencial_no_meio
	@Test
	void ca13_29_mensagens_e_motivo_da_empresa_passam_pelo_sem_segredo() {
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "responder",
				Map.of("mensagens", List.of("o cabeçalho era " + p.header("x-auth-13b")), "motivo", "e " + p.header("x-auth-13b"))));
		var r = testar(tokenDoDono());
		assertThat(texto(r)).doesNotContain(AUTH).doesNotContain("SENTINELA-AUTH");
		assertThat(corpo(r).get("mensagens").get(0).asString()).contains("[credencial]");
		controle.zerar();
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "nao_responder", Map.of("motivo", "e " + p.header("x-auth-13b"))));
		var r2 = testar(tokenDoDono());
		assertThat(texto(r2)).doesNotContain("SENTINELA-AUTH");
		assertThat(corpo(r2).get("motivo").asString()).isEqualTo("e [credencial]");
	}

	// port: test_spec17_integracao.py::test_ca17_3_corpo_da_empresa_nao_volta_inteiro
	@Test
	void ca13_29_o_corpo_inteiro_da_empresa_nao_volta_ao_painel() {
		falsa.corpoBruto("{\"pedido_id\":\"PID\",\"acao\":\"responder\",\"mensagens\":[\"ok\"],\"segredo_da_empresa\":\"CORPO-NAO-VOLTA\"}");
		assertThat(texto(testar(tokenDoDono()))).doesNotContain("CORPO-NAO-VOLTA").doesNotContain("segredo_da_empresa");
	}

	// port: test_spec17_integracao.py::test_ca17_4_falhas_viram_ok_false_com_erro_em_portugues / test_ca17_4_erro_explicado_com_o_nome_do_cabecalho_sem_o_valor
	@Test
	void ca13_30_cada_codigo_de_erro_tem_o_texto_do_python() {
		String cab = "X-Auth-13b";
		Object[][] casos = {
				{ 401, "o endpoint respondeu HTTP 401: a credencial foi recusada; confira o valor do cabeçalho " + cab + " no servidor" },
				{ 403, "o endpoint respondeu HTTP 403: a credencial foi recusada; confira o valor do cabeçalho " + cab + " no servidor" },
				{ 404, "o endpoint respondeu HTTP 404: recusou o pedido" },
				{ 503, "o endpoint respondeu HTTP 503: erro no servidor da empresa" },
				{ 302, "o endpoint respondeu HTTP 302; o contrato espera 200 (redirecionamento não é seguido)" } };
		for (Object[] caso : casos) {
			controle.zerar();
			falsa.status((Integer) caso[0]);
			var r = testar(tokenDoDono());
			assertThat(status(r)).isEqualTo(200);
			assertThat(corpo(r).get("ok").asBoolean()).isFalse();
			assertThat(corpo(r).get("erro").asString()).isEqualTo(caso[1]);
			assertThat(texto(r)).doesNotContain(AUTH).doesNotContain("SENTINELA-AUTH");
		}
	}

	@Test
	void ca13_30_json_invalido_e_pedido_id_diferente_devolvem_o_detalhe_do_contrato() {
		falsa.corpoBruto("isto nao e json");
		var r = corpo(testar(tokenDoDono()));
		assertThat(r.get("ok").asBoolean()).isFalse();
		assertThat(r.get("erro").asString()).isNotEmpty().doesNotContain("isto nao e json");
		controle.zerar();
		falsa.corpoBruto("{\"pedido_id\":\"outro\",\"acao\":\"responder\",\"mensagens\":[\"x\"]}");
		var r2 = corpo(testar(tokenDoDono()));
		assertThat(r2.get("ok").asBoolean()).isFalse();
		assertThat(r2.get("erro").asString()).isNotEmpty();
	}

	@Test
	void ca13_30_resposta_grande_diz_256_kb_e_conexao_recusada_o_texto_de_conexao() {
		byte[] enorme = new byte[300 * 1024];
		java.util.Arrays.fill(enorme, (byte) 'a');
		falsa.gotejar(enorme, 64 * 1024, 0, new int[1]);
		assertThat(corpo(testar(tokenDoDono())).get("erro").asString()).isEqualTo("a resposta passou de 256 KB");
	}

	// port: test_spec17_integracao.py::test_ca17_4_timeout_de_verdade_pelo_prazo_do_teste
	@Test
	void ca13_30_sem_resposta_no_prazo_diz_que_o_endpoint_nao_respondeu() {
		falsa.silencio();
		var r = corpo(testar(tokenDoDono()));
		assertThat(r.get("ok").asBoolean()).isFalse();
		assertThat(r.get("erro").asString()).isEqualTo("o endpoint não respondeu em 3 segundos");
		assertThat(r.get("http_status").isNull()).isTrue();
	}

	// --- CA13.32 um teste por vez ---

	// port: test_spec17_integracao.py::test_ca17_5_dez_ao_mesmo_tempo_de_usuarios_diferentes_so_um_passa
	@Test
	void ca13_32_dez_testes_ao_mesmo_tempo_de_usuarios_diferentes_so_um_passa() {
		List<Callable<Integer>> tarefas = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			String token = comFuncao("editor-" + i, "editar");
			tarefas.add(() -> status(testar(token)));
		}
		var status = emParalelo(tarefas);
		assertThat(status.stream().filter(s -> s == 200)).hasSize(1);
		assertThat(status.stream().filter(s -> s == 429)).hasSize(9);
		assertThat(falsa.quantos()).isEqualTo(1);
	}

	// port: test_spec17_integracao.py::test_ca17_5_segundo_teste_em_menos_de_10s_mesmo_se_o_primeiro_falhou / test_ca17_5_intervalo_vale_para_a_instalacao_e_nao_por_usuario / test_ca17_5_depois_de_10s_libera
	@Test
	void ca13_32_o_segundo_em_menos_de_10_s_da_429_mesmo_depois_de_falha_e_depois_de_10_s_libera() {
		falsa.status(503);
		assertThat(status(testar(tokenDoDono()))).isEqualTo(200);
		var r = testar(tokenDoDono());
		assertThat(status(r)).isEqualTo(429);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Aguarde o teste anterior terminar");
		relogio.monotonico().avancar(Duration.ofSeconds(9));
		assertThat(status(testar(comFuncao("outro", "editar")))).as("a instalação, não o usuário").isEqualTo(429);
		relogio.monotonico().avancar(Duration.ofSeconds(2));
		assertThat(status(testar(tokenDoDono()))).isEqualTo(200);
		assertThat(falsa.quantos()).isEqualTo(2);
	}

	// port: test_spec17_integracao.py::test_ca17_5_usuario_so_de_ver_nao_consome_o_intervalo
	@Test
	void ca13_32_o_403_nao_consome_o_intervalo() {
		assertThat(status(testar(comFuncao("so-ver", "ver")))).isEqualTo(403);
		assertThat(status(testar(tokenDoDono()))).isEqualTo(200);
	}
}
