package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.13 (fios, at.py:561-585 e ra.py:43-52): cada pessoa lista e abre só os próprios fios (isolamento por usuario_id), 404
 * "Conversa não encontrada" para o de outra pessoa em qualquer direção e para fio inexistente ou malicioso, lista de até 50 fios,
 * mensagens até 200, título cortado em 80 pontos de código, firewall do Spring no {fio_id} (D17).
 */
class FiosDaAssistenteTest extends BaseDaAssistente {

	private static final String NAO_ENCONTRADA = "{\"detail\":\"Conversa não encontrada\"}";

	// port: test_spec42_assistente.py::test_ca42_10_cada_pessoa_lista_e_abre_so_os_proprios_fios
	@Test
	void ca17_13_cada_pessoa_lista_e_abre_so_os_proprios_fios_e_o_de_outra_da_404_em_toda_direcao() {
		var tec = usuario("tecnica", SO_ASSISTENTE);
		var outro = usuario("outro", SO_ASSISTENTE);
		String fMaster = perguntarOk("do master").path("fio_id").asString();
		String fTec = ok(perguntar("do tecnico", null, tec.token())).path("fio_id").asString();
		String fOut = ok(perguntar("do outro", null, outro.token())).path("fio_id").asString();
		assertThat(campo(ok(get(R_FIOS)), "fio_id")).containsExactly(fMaster);
		assertThat(campo(ok(getComo(tec.token(), R_FIOS)), "fio_id")).containsExactly(fTec);
		assertThat(campo(ok(getComo(outro.token(), R_FIOS)), "fio_id")).containsExactly(fOut);
		assertThat(ok(getComo(tec.token(), R_FIOS)).get(0).path("titulo").asString()).isEqualTo("do tecnico");
		String[][] pares = { { fMaster, tec.token() }, { fTec, tokenDoDono }, { fTec, outro.token() }, { fOut, tec.token() } };
		for (String[] par : pares) {
			var r = getComo(par[1], R_FIOS + "/" + par[0]);
			assertThat(r.status()).isEqualTo(404);
			assertThat(r.corpo()).isEqualTo(NAO_ENCONTRADA);
			assertThat(r.corpo()).doesNotContain("do ");
		}
		assertThat(ok(getComo(tec.token(), R_FIOS + "/" + fTec)).path("mensagens").get(0).path("texto").asString()).isEqualTo("do tecnico");
	}

	// port: test_spec42_assistente.py::test_ca42_10_perguntar_no_fio_de_outra_pessoa_da_404_sem_gravar_nem_chamar_a_api
	@Test
	void ca17_13_perguntar_no_fio_de_outra_pessoa_da_404_sem_gravar_nem_chamar_a_api() {
		var tec = usuario("tecnica", SO_ASSISTENTE);
		String fMaster = perguntarOk("do master").path("fio_id").asString();
		int chamadasAntes = chamadas().size();
		var antes = linhas();
		var r = perguntar("invasão", fMaster, tec.token());
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.corpo()).isEqualTo(NAO_ENCONTRADA);
		assertThat(chamadas()).hasSize(chamadasAntes);
		assertThat(linhas()).isEqualTo(antes);
	}

	// port: test_spec42_assistente.py::test_ca42_10_fio_inexistente_ou_malicioso_da_404_sem_excecao
	@Test
	void ca17_13_fio_inexistente_ou_malicioso_da_404_sem_excecao() {
		perguntarOk("existente");
		for (String fio : List.of("nao-existe", "' OR 1=1 --", "%", "..", "a".repeat(64), "0")) {
			assertThat(perguntar("x", fio).status()).as(fio).isEqualTo(404);
		}
		assertThat(perguntar("x", "ção-" + pontoDeCodigo(0x1F600)).status()).isEqualTo(404);
		for (String fio : List.of("nao-existe", "a".repeat(64), "0", "x%27%20OR%201=1")) {
			assertThat(get(R_FIOS + "/" + fio).status()).as(fio).isEqualTo(404);
		}
		assertThat(chamadas()).hasSize(1);
	}

	@Test
	void ca17_13_caractere_fora_do_ascii_no_caminho_do_get_da_400_do_firewall_e_no_corpo_do_post_da_404() {
		var r = get(R_FIOS + "/ção");
		assertThat(r.status()).isEqualTo(400);
		assertThat(get(R_FIOS + "/a%2Fb").status()).isEqualTo(400);
		assertThat(get(R_FIOS + "/a;b").status()).isEqualTo(400);
		assertThat(get(R_FIOS + "/a%00b").status()).isEqualTo(400);
		assertThat(perguntar("x", "ção").status()).isEqualTo(404);
	}

	// port: test_spec42_assistente.py::test_ca42_10_o_mesmo_nome_de_fio_em_duas_pessoas_continua_separado
	@Test
	void ca17_13_o_mesmo_fio_id_gravado_para_duas_pessoas_continua_separado() {
		var tec = usuario("tecnica", SO_ASSISTENTE);
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES ('comum', NULL, 'x', 'user', "
				+ "'texto-0', ?)").param(agoraMenos(5, false)).update();
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES ('comum', ?, 'x', 'user', "
				+ "'texto-1', ?)").params(tec.id(), agoraMenos(5, false)).update();
		assertThat(campo(ok(get(R_FIOS + "/comum")).path("mensagens"), "texto")).containsExactly("texto-0");
		assertThat(campo(ok(getComo(tec.token(), R_FIOS + "/comum")).path("mensagens"), "texto")).containsExactly("texto-1");
	}

	// port: test_spec42_assistente.py::test_ca42_10_titulo_do_fio_e_cortado_e_conta_as_mensagens
	@Test
	void ca17_13_titulo_com_80_pontos_de_codigo_mais_a_marca_e_conta_as_mensagens() {
		perguntarOk("t".repeat(300));
		var fios = ok(get(R_FIOS));
		assertThat(fios).hasSize(1);
		assertThat(fios.get(0).path("titulo").asString()).isEqualTo("t".repeat(80) + "… (cortado)");
		assertThat(fios.get(0).path("mensagens").asInt()).isEqualTo(2);
		assertThat(fios.get(0).propertyNames()).containsExactly("fio_id", "titulo", "mensagens", "ultima_em");
	}

	@Test
	void ca17_13_titulo_conta_pontos_de_codigo_e_nao_unidades_utf16() {
		perguntarOk(pontoDeCodigo(0x1F600).repeat(81));
		assertThat(ok(get(R_FIOS)).get(0).path("titulo").asString()).isEqualTo(pontoDeCodigo(0x1F600).repeat(80) + "… (cortado)");
	}

	@Test
	void ca17_13_a_lista_tem_ate_50_fios_do_mais_recente_max_id_para_o_mais_antigo() {
		for (int i = 0; i < 55; i++) {
			jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES (?, NULL, 'master', 'user', "
					+ "?, ?)").params(String.format("fio-%02d", i), "pergunta " + i, agoraMenos(500 - i, false)).update();
		}
		var fios = ok(get(R_FIOS));
		assertThat(fios).hasSize(50);
		assertThat(fios.get(0).path("fio_id").asString()).isEqualTo("fio-54");
		assertThat(fios.get(49).path("fio_id").asString()).isEqualTo("fio-05");
	}

	@Test
	void ca17_13_abrir_devolve_ate_200_mensagens_por_id_com_id_papel_texto_criado_em_e_fontes() {
		semearFio("longo", 230, "m");
		var r = ok(get(R_FIOS + "/longo"));
		assertThat(r.propertyNames()).containsExactly("fio_id", "mensagens");
		assertThat(r.path("mensagens")).hasSize(200);
		var ids = new ArrayList<Long>();
		r.path("mensagens").forEach(m -> ids.add(m.path("id").asLong()));
		assertThat(ids).isSorted();
		var primeira = r.path("mensagens").get(0);
		assertThat(primeira.propertyNames()).containsExactly("id", "papel", "texto", "criado_em", "fontes");
		assertThat(primeira.path("fontes").isArray()).isTrue();
		assertThat(primeira.path("fontes")).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_10_fontes_json_nao_tem_a_saida_das_ferramentas
	@Test
	void ca17_13_fontes_json_so_tem_ferramenta_argumentos_e_tamanho_da_saida() {
		var c = cenario();
		roteiro(varias(pede("buscar_logs", mapa("nivel", "ERROR")), pede("mensagens_conversa", mapa("conversa_id", c.conversa())),
				pede("ler_documento", mapa("nome", "manual-tecnico")), pede("config_numero", mapa("numero_id", 424242))),
				resposta("feito\nFontes: x"));
		var r = perguntarOk("oi");
		String bruto = (String) linhas().get(1).get("fontes_json");
		var fontes = JSON.readTree(bruto);
		assertThat(fontes).isEqualTo(r.path("fontes"));
		assertThat(fontes).hasSize(4);
		for (var f : fontes) {
			assertThat(f.propertyNames()).containsExactly("ferramenta", "argumentos", "tamanho_saida");
			assertThat(f.path("tamanho_saida").isInt() || f.path("tamanho_saida").isLong()).isTrue();
			assertThat(f.path("tamanho_saida").asInt()).isPositive();
		}
		assertThat(fontes.get(0).path("argumentos")).isEqualTo(JSON.readTree("{\"nivel\":\"ERROR\"}"));
		assertThat(fontes.get(3).path("argumentos")).isEqualTo(JSON.readTree("{\"numero_id\":424242}"));
		for (String pedaco : List.of("gateway respondeu 502", "timeout no endpoint", "Cadê meu boleto", "Manual técnico do atendimento", "não existe número")) {
			assertThat(bruto).doesNotContain(pedaco);
		}
		assertThat(fontes.get(2).path("tamanho_saida").asInt()).isGreaterThan(500);
		var fio = ok(get(R_FIOS + "/" + r.path("fio_id").asString())).path("mensagens");
		assertThat(fio.get(0).path("fontes")).isEmpty();
		assertThat(fio.get(1).path("fontes")).isEqualTo(fontes);
		assertThat(campo(fio, "papel")).containsExactly("user", "assistant");
	}

	@Test
	void ca17_13_o_gravado_em_json_vai_com_ensure_ascii_false_e_separadores_do_python() {
		roteiro(PonteDaAssistente.ferramenta("buscar_logs", mapa("busca", "ação")), resposta("ok\nFontes: x"));
		perguntarOk("oi");
		assertThat((String) linhas().get(1).get("fontes_json")).startsWith("[{\"ferramenta\": \"buscar_logs\", \"argumentos\": {\"busca\": \"ação\"}, \"tamanho_saida\": ");
	}
}
