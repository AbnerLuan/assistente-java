package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.11 (histórico e contexto, at.py:689-697 e :709-720) e CA17.12 (gravação e resposta, at.py:551-558 e :709-734). Portes de
 * test_ca42_8_fio_*, test_ca42_8_acrescenta_fontes_quando_o_modelo_esquece, test_ca42_8_tokens_somam_todas_as_chamadas_do_laco,
 * test_ca42_8_perguntas_simultaneas_geram_fios_separados e os ataques de Unicode e surrogate.
 */
class ContextoEGravacaoTest extends BaseDaAssistente {

	// ---------- CA17.11 ----------

	// port: test_spec42_assistente.py::test_ca42_8_fio_leva_no_maximo_as_ultimas_10_mensagens
	@Test
	void ca17_11_fio_com_14_mensagens_leva_as_10_ultimas_e_a_nova_com_a_hora_local() {
		semearFio("fio-longo", 14, "msg");
		perguntarOk("nova", "fio-longo");
		var msgs = chamada(0).path("messages");
		assertThat(msgs).hasSize(11);
		var antes = new java.util.ArrayList<String>();
		for (int i = 0; i < 10; i++) {
			antes.add(msgs.get(i).path("content").asString());
		}
		assertThat(antes).containsExactly("msg 4", "msg 5", "msg 6", "msg 7", "msg 8", "msg 9", "msg 10", "msg 11", "msg 12", "msg 13");
		assertThat(msgs.get(0).path("role").asString()).isEqualTo("user");
		assertThat(msgs.get(10).path("role").asString()).isEqualTo("user");
		assertThat(msgs.get(10).path("content").asString()).isEqualTo("Agora (hora local do servidor): 2026-10-16T14:30:00\n\nnova");
	}

	// port: test_spec42_assistente.py::test_ca42_8_historico_que_comecaria_por_assistant_descarta_a_ponta
	@Test
	void ca17_11_historico_que_comecaria_por_assistant_descarta_a_ponta() {
		semearFio("fio-impar", 11, "h");
		perguntarOk("nova", "fio-impar");
		var msgs = chamada(0).path("messages");
		assertThat(msgs.get(0).path("role").asString()).isEqualTo("user");
		assertThat(msgs.get(0).path("content").asString()).isEqualTo("h 2");
		assertThat(msgs).hasSize(10);
	}

	private tools.jackson.databind.JsonNode perguntarOk(String p, String fio) {
		return ok(perguntar(p, fio));
	}

	// port: test_spec42_assistente.py::test_ca42_8_fio_novo_nao_leva_contexto_de_outro_fio
	@Test
	void ca17_11_fio_novo_leva_so_a_pergunta() {
		perguntarOk("primeira");
		perguntarOk("segunda");
		assertThat(chamada(1).path("messages")).hasSize(1);
		assertThat(chamada(1).path("messages").get(0).path("content").asString()).endsWith("segunda");
	}

	// port: test_spec42_assistente.py::test_ca42_8_o_fio_continua_com_a_resposta_anterior_no_contexto
	@Test
	void ca17_11_a_segunda_pergunta_no_mesmo_fio_leva_user_assistant_user() {
		roteiro(resposta("Resposta um.\nFontes: x"));
		String fio = perguntarOk("primeira").path("fio_id").asString();
		perguntarOk("segunda", fio);
		var msgs = chamada(1).path("messages");
		assertThat(msgs).hasSize(3);
		assertThat(List.of(msgs.get(0).path("role").asString(), msgs.get(1).path("role").asString(), msgs.get(2).path("role").asString()))
			.containsExactly("user", "assistant", "user");
		assertThat(msgs.get(1).path("content").asString()).isEqualTo("Resposta um.\nFontes: x");
	}

	@Test
	void ca17_11_o_historico_e_por_fio_id_e_usuario_id_e_o_mesmo_fio_de_outra_pessoa_nao_entra() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES ('comum', NULL, 'master', "
				+ "'user', 'do-dono', ?), ('comum', ?, 'tecnica', 'user', 'da-tecnica', ?)").params(agoraMenos(9, false), t.id(), agoraMenos(8, false))
			.update();
		ok(perguntar("nova", "comum", t.token()));
		var msgs = chamada(0).path("messages");
		assertThat(msgs).hasSize(2);
		assertThat(msgs.toString()).contains("da-tecnica").doesNotContain("do-dono");
	}

	// ---------- CA17.12 ----------

	@Test
	void ca17_12_a_resposta_tem_fio_id_de_32_hex_minusculos_que_muda_a_cada_fio() {
		var a = perguntarOk("um");
		var b = perguntarOk("dois");
		assertThat(a.propertyNames()).containsExactly("fio_id", "resposta", "fontes");
		assertThat(a.path("fio_id").asString()).matches(Pattern.compile("[0-9a-f]{32}"));
		assertThat(a.path("fio_id").asString()).isNotEqualTo(b.path("fio_id").asString());
		assertThat(a.path("fontes").isArray()).isTrue();
	}

	// port: test_spec42_assistente.py::test_ca42_8_perguntas_simultaneas_geram_fios_separados
	@Test
	void ca17_12_cinco_perguntas_simultaneas_sem_fio_dao_cinco_fios_e_dez_linhas() {
		var rs = emParaleloPerguntas(5, "p", tokenDoDono);
		var fios = new HashSet<String>();
		for (var r : rs) {
			fios.add(ok(r).path("fio_id").asString());
		}
		assertThat(fios).hasSize(5);
		assertThat(linhas()).hasSize(10);
	}

	@Test
	void ca17_12_duas_linhas_por_pergunta_a_do_user_gravada_antes_da_chamada_com_strip_e_limpar() {
		PonteDaAssistente.padrao(PonteDaAssistente.texto("ok\nFontes: x").atrasada(200));
		var f = java.util.concurrent.CompletableFuture.supplyAsync(() -> perguntar("   com espaços   "));
		esperarAte(() -> !chamadas().isEmpty(), 10);
		var durante = linhas();
		assertThat(durante).as("a pergunta já está gravada enquanto a API ainda não respondeu").hasSize(1);
		assertThat(durante.get(0).get("papel")).isEqualTo("user");
		assertThat(durante.get(0).get("texto")).isEqualTo("com espaços");
		assertThat(((Number) durante.get(0).get("tokens_entrada")).intValue()).isZero();
		assertThat(durante.get(0).get("modelo")).isNull();
		assertThat(f.join().status()).isEqualTo(200);
		assertThat(linhas()).hasSize(2);
		assertThat(linhas().get(1).get("papel")).isEqualTo("assistant");
	}

	// port: test_spec42_assistente.py::test_ca42_8_tokens_somam_todas_as_chamadas_do_laco
	@Test
	void ca17_12_tres_chamadas_com_usage_10_5_somam_30_15_e_o_modelo() {
		roteiro(PonteDaAssistente.ferramenta("estado_numeros", Map.of()), PonteDaAssistente.ferramenta("estado_numeros", Map.of(), "b"),
				resposta("f.\nFontes: x"));
		perguntarOk("oi");
		var a = linhas().get(1);
		assertThat(((Number) a.get("tokens_entrada")).intValue()).isEqualTo(30);
		assertThat(((Number) a.get("tokens_saida")).intValue()).isEqualTo(15);
		assertThat(a.get("modelo")).isEqualTo("claude-sonnet-5-5");
		assertThat(((Number) linhas().get(0).get("tokens_entrada")).intValue()).isZero();
	}

	@Test
	void ca17_12_cache_lido_e_cache_gravado_somam_na_entrada() {
		roteiro(resposta("f.\nFontes: x").comUso(10, 7, 3, 5));
		perguntarOk("oi");
		assertThat(((Number) linhas().get(1).get("tokens_entrada")).intValue()).isEqualTo(20);
		assertThat(((Number) linhas().get(1).get("tokens_saida")).intValue()).isEqualTo(5);
		assertThat(jdbc.sql("SELECT count(*) FROM uso").query(Long.class).single()).as("a assistente não grava uso (D6)").isZero();
	}

	// port: test_spec42_assistente.py::test_ca42_8_acrescenta_fontes_quando_o_modelo_esquece
	@Test
	void ca17_12_acrescenta_fontes_quando_o_modelo_esquece_e_respeita_fontes_em_qualquer_caixa() {
		roteiro(PonteDaAssistente.ferramenta("estado_numeros", Map.of()), resposta("Está tudo bem."),
				PonteDaAssistente.ferramenta("estado_numeros", Map.of()), resposta("Ok.\n\nfontes: manual"));
		var r = perguntarOk("a");
		assertThat(r.path("resposta").asString()).isEqualTo("Está tudo bem.\n\nFontes: estado_numeros");
		assertThat(perguntarOk("b").path("resposta").asString()).isEqualTo("Ok.\n\nfontes: manual");
	}

	@Test
	void ca17_12_o_rotulo_das_fontes_usa_o_str_do_python_nos_argumentos() {
		roteiro(varias(pede("buscar_logs", mapa("nivel", "ERROR", "limite", 1)), pede("pedidos_recentes", mapa("so_erros", true)),
				pede("estado_numeros", Map.of())), resposta("Feito."));
		var r = perguntarOk("oi");
		assertThat(r.path("resposta").asString())
			.isEqualTo("Feito.\n\nFontes: buscar_logs(nivel=ERROR, limite=1); pedidos_recentes(so_erros=True); estado_numeros");
	}

	// port: test_spec42_assistente.py::test_resposta_do_modelo_com_surrogate_solto_nao_vira_500
	@Test
	void ca17_12_resposta_com_surrogate_solto_da_200_com_ponto_de_interrogacao() {
		roteiro(PonteDaAssistente.textoComJsonCru("texto \\ud83d solto\\nFontes: x"));
		var r = ok(perguntar("oi"));
		assertThat(r.path("resposta").asString()).isEqualTo("texto ? solto\nFontes: x");
		assertThat(linhas().get(1).get("texto")).isEqualTo("texto ? solto\nFontes: x");
	}

	// port: test_spec42_assistente.py::test_pergunta_com_unicode_e_gravada_e_devolvida_intacta
	@Test
	void ca17_12_pergunta_com_chines_emoji_rtl_e_acento_combinante_e_gravada_enviada_e_devolvida_intacta() {
		String texto = "Por que o número " + "\u65e5\u672c\u8a9e" + " não respondeu? " + pontoDeCodigo(0x1F600) + " ação \u202e RTL \u0301";
		roteiro(resposta("Resposta " + pontoDeCodigo(0x1F600) + "\u65e5\u672c\u8a9e\n\nFontes: manual"));
		var r = perguntarOk(texto);
		assertThat(r.path("resposta").asString()).startsWith("Resposta " + pontoDeCodigo(0x1F600));
		assertThat(linhas().get(0).get("texto")).isEqualTo(texto);
		assertThat(chamada(0).path("messages").get(0).path("content").asString()).contains(texto);
		var fio = ok(get(R_FIOS + "/" + r.path("fio_id").asString()));
		assertThat(fio.path("mensagens").get(0).path("texto").asString()).isEqualTo(texto);
	}
}
