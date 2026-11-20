package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * CA06.9 e CA06.10: {@code GET /api/conversas/{id}/mensagens} em {@code id DESC}, {@code limite} 1..200 (padrão 50),
 * {@code proximo} = id da última quando a página veio cheia, só da conversa, e a exibição ({@code para_exibicao}: carimbo
 * fora, cabeçalho de grupo vira {@code autor}, marcador vira {@code tipo}, escape e recuo desfeitos, atendente). Portado
 * de test_api.py (paginação, parâmetros, isolamento), test_mensagens_exibicao.py, test_volta8_qa.py e test_volta8_qa2.py
 * (a parte da rota, com o conteúdo semeado direto no banco).
 */
class MensagensDeConversaTest extends BaseDeConversas {

	private static final String CARIMBO = "[segunda-feira, 02/10/2026 10:00]";
	private static final String B = "\\";

	private long a;

	@BeforeEach
	void conversaDoTeste() {
		a = novaConversa(JID_A);
	}

	private JsonNode pagina(long conversa, String query) {
		return ok(leitura(url(conversa, "/mensagens") + query));
	}

	private List<Long> ids(JsonNode pagina) {
		var ids = new ArrayList<Long>();
		pagina.get("mensagens").forEach(m -> ids.add(m.get("id").asLong()));
		return ids;
	}

	private JsonNode unica(long conversa, String papel, String conteudo) {
		sql("DELETE FROM mensagem WHERE conversa_id = ?", conversa);
		mensagem(conversa, papel, conteudo);
		return pagina(conversa, "").get("mensagens").get(0);
	}

	// --- CA06.9: paginação ---

	@Test
	void ca06_9_conversa_sem_mensagens_devolve_lista_vazia_e_proximo_nulo() {
		var r = leitura(url(a, "/mensagens"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(compacto(r)).isEqualTo("{\"mensagens\":[],\"proximo\":null}");
		// port: test_mensagens_vazio
	}

	@Test
	void ca06_9_cada_item_tem_as_colunas_de_mensagem_mais_tipo_autor_e_texto_na_ordem_do_python() {
		long m = mensagem(a, "user", CARIMBO + " oi", "2026-10-02T10:00:00");
		sql("UPDATE mensagem SET autor_jid = ?, autor_nome = 'Ana', wa_msg_id = 'WA1' WHERE id = ?", JID_B, m);
		var item = pagina(a, "").get("mensagens").get(0);
		assertThat(chaves(item)).containsExactly("id", "conversa_id", "jid", "papel", "autor_jid", "autor_nome", "conteudo",
				"criado_em", "wa_msg_id", "pedido_id", "tipo", "autor", "texto");
		assertThat(item.get("id").asLong()).isEqualTo(m);
		assertThat(item.get("conversa_id").asLong()).isEqualTo(a);
		assertThat(item.get("jid").asString()).isEqualTo(JID_A);
		assertThat(item.get("papel").asString()).isEqualTo("user");
		assertThat(item.get("autor_jid").asString()).isEqualTo(JID_B);
		assertThat(item.get("autor_nome").asString()).isEqualTo("Ana");
		assertThat(item.get("conteudo").asString()).as("o conteúdo gravado não muda: é o que o Claude vê")
			.isEqualTo(CARIMBO + " oi");
		assertThat(item.get("criado_em").asString()).isEqualTo("2026-10-02T10:00:00");
		assertThat(item.get("wa_msg_id").asString()).isEqualTo("WA1");
		assertThat(item.get("pedido_id").isNull()).isTrue();
		assertThat(item.get("tipo").asString()).isEqualTo("texto");
		assertThat(item.get("autor").isNull()).isTrue();
		assertThat(item.get("texto").asString()).isEqualTo("oi");
	}

	@Test
	void ca06_9_a_ordem_e_por_id_decrescente_e_o_limite_padrao_e_50() {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 55; i++) {
			ids.add(mensagem(a, i % 2 == 0 ? "user" : "assistant", "m" + i));
		}
		var p = pagina(a, "");
		var vistos = ids(p);
		assertThat(vistos).hasSize(50);
		assertThat(vistos).isSortedAccordingTo(java.util.Comparator.reverseOrder());
		assertThat(vistos.getFirst()).isEqualTo(ids.getLast());
		assertThat(p.get("proximo").asLong()).isEqualTo(vistos.getLast());
	}

	@Test
	void ca06_9_proximo_e_o_id_da_ultima_quando_a_pagina_veio_cheia_e_nulo_quando_nao() {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 5; i++) {
			ids.add(mensagem(a, "user", "m" + i));
		}
		var cheia = pagina(a, "?limite=3");
		assertThat(ids(cheia)).containsExactly(ids.get(4), ids.get(3), ids.get(2));
		assertThat(cheia.get("proximo").asLong()).isEqualTo(ids.get(2));
		var resto = pagina(a, "?limite=3&antes_de=" + ids.get(2));
		assertThat(ids(resto)).containsExactly(ids.get(1), ids.get(0));
		assertThat(resto.get("proximo").isNull()).isTrue();
	}

	@Test
	void ca06_9_pagina_exatamente_cheia_na_ultima_ainda_traz_proximo_e_a_seguinte_vem_vazia() {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 6; i++) {
			ids.add(mensagem(a, "user", "m" + i));
		}
		var p2 = pagina(a, "?limite=3&antes_de=" + ids.get(3));
		assertThat(p2.get("proximo").asLong()).isEqualTo(ids.get(0));
		var p3 = pagina(a, "?limite=3&antes_de=" + ids.get(0));
		assertThat(p3.get("mensagens").size()).isZero();
		assertThat(p3.get("proximo").isNull()).isTrue();
	}

	@Test
	void ca06_9_seguir_proximo_como_antes_de_percorre_tudo_sem_repetir() {
		for (int i = 0; i < 11; i++) {
			mensagem(a, "user", "m" + i);
		}
		var vistos = new ArrayList<Long>();
		Long antes = null;
		int paginas = 0;
		while (true) {
			var p = pagina(a, "?limite=4" + (antes == null ? "" : "&antes_de=" + antes));
			vistos.addAll(ids(p));
			paginas++;
			if (p.get("proximo").isNull()) {
				break;
			}
			antes = p.get("proximo").asLong();
			assertThat(paginas).isLessThan(10);
		}
		assertThat(vistos).hasSize(11).doesNotHaveDuplicates().isSortedAccordingTo(java.util.Comparator.reverseOrder());
		// port: test_mensagens_paginacao
	}

	@Test
	void ca06_9_limite_200_passa_e_201_e_zero_dao_422_com_o_type_do_pydantic() {
		assertThat(status(leitura(url(a, "/mensagens?limite=200")))).isEqualTo(200);
		assertThat(status(leitura(url(a, "/mensagens?limite=1")))).isEqualTo(200);
		espera422(leitura(url(a, "/mensagens?limite=0")), "greater_than_equal", MAIOR_QUE_UM, "query", "limite");
		espera422(leitura(url(a, "/mensagens?limite=-1")), "greater_than_equal", MAIOR_QUE_UM, "query", "limite");
		espera422(leitura(url(a, "/mensagens?limite=201")), "less_than_equal", "Input should be less than or equal to 200",
				"query", "limite");
		espera422(leitura(url(a, "/mensagens?limite=x")), "int_parsing", INT_PARSING, "query", "limite");
		// port: test_mensagens_parametros_invalidos_422
	}

	@Test
	void ca06_9_antes_de_zero_ou_ruim_da_422_e_o_maximo_da_200() {
		espera422(leitura(url(a, "/mensagens?antes_de=0")), "greater_than_equal", MAIOR_QUE_UM, "query", "antes_de");
		espera422(leitura(url(a, "/mensagens?antes_de=-5")), "greater_than_equal", MAIOR_QUE_UM, "query", "antes_de");
		espera422(leitura(url(a, "/mensagens?antes_de=x")), "int_parsing", INT_PARSING, "query", "antes_de");
		espera422(leitura(url(a, "/mensagens?antes_de=9223372036854775808")), "less_than_equal", MENOR_QUE_MAX, "query",
				"antes_de");
		assertThat(status(leitura(url(a, "/mensagens?antes_de=" + MAIOR_ID)))).isEqualTo(200);
		var r = leitura(url(a, "/mensagens?limite=0&antes_de=0"));
		assertThat(erros(r)).hasSize(2);
		// port: test_mensagens_antes_de_extremos_nao_da_500
	}

	@Test
	void ca06_9_so_traz_as_mensagens_da_propria_conversa_mesmo_com_o_mesmo_jid_em_outro_numero() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long linha = novaConversa(n2, JID_A, 1);
		long b = novaConversa(JID_B);
		mensagem(a, "user", "da conversa A");
		mensagem(linha, "user", "segredo do mesmo jid em outro numero");
		long deB = mensagem(b, "user", "segredo de B");
		var r = leitura(url(a, "/mensagens?antes_de=" + (deB + 1000)));
		assertThat(texto(r)).contains("da conversa A").doesNotContain("segredo");
		assertThat(ids(corpo(r))).hasSize(1);
		// port: test_mensagens_isoladas_por_jid
	}

	@Test
	void ca06_9_conversa_inexistente_da_404_id_invalido_da_422_e_sem_token_da_401() {
		espera(leitura(url(987654, "/mensagens")), 404, NAO_ENCONTRADA);
		espera422(leitura(url(0, "/mensagens")), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		espera(obter(url(a, "/mensagens"), null), 401, AUSENTE);
		espera(obter(url(a, "/mensagens"), "lixo"), 401, INVALIDO);
	}

	@Test
	void ca06_9_o_404_vem_depois_do_422_da_query() {
		espera422(leitura(url(987654, "/mensagens?limite=0")), "greater_than_equal", MAIOR_QUE_UM, "query", "limite");
	}

	@Test
	void ca06_9_mensagem_sem_horario_vem_com_criado_em_nulo_e_unicode_volta_igual() {
		mensagem(a, "user", "oi 🎉 שלום", null);
		var item = pagina(a, "").get("mensagens").get(0);
		assertThat(item.get("criado_em").isNull()).isTrue();
		assertThat(item.get("texto").asString()).isEqualTo("oi 🎉 שלום");
		// port: test_api_mostra_mensagem_sem_horario
	}

	@Test
	void ca06_9_a_leitura_nao_grava_auditoria() {
		mensagem(a, "user", "oi");
		pagina(a, "");
		assertThat(auditoriaTodas()).isEmpty();
	}

	// --- CA06.10: exibição ---

	@Test
	void ca06_10_o_carimbo_sai_e_o_marcador_vira_tipo() {
		assertThat(unica(a, "user", CARIMBO + " oi").get("texto").asString()).isEqualTo("oi");
		var img = unica(a, "user", CARIMBO + " [imagem] um gato");
		assertThat(img.get("tipo").asString()).isEqualTo("imagem");
		assertThat(img.get("texto").asString()).isEqualTo("um gato");
		var aud = unica(a, "user", CARIMBO + " [áudio] me lembra");
		assertThat(aud.get("tipo").asString()).isEqualTo("audio");
		assertThat(aud.get("texto").asString()).isEqualTo("me lembra");
		var mid = unica(a, "user", CARIMBO + " [mídia]");
		assertThat(mid.get("tipo").asString()).isEqualTo("midia");
		assertThat(mid.get("texto").asString()).isEmpty();
		// port: test_para_exibicao (parametrize), test_audio_individual_gravado_com_marcador_e_exposto
	}

	@Test
	void ca06_10_marcador_so_vale_seguido_de_fim_espaco_ou_quebra() {
		assertThat(unica(a, "user", CARIMBO + " [imagem]x").get("tipo").asString()).isEqualTo("texto");
		assertThat(unica(a, "user", CARIMBO + " [imagem]x").get("texto").asString()).isEqualTo("[imagem]x");
		assertThat(unica(a, "user", CARIMBO + " [Imagem] x").get("tipo").asString()).isEqualTo("texto");
		var quebra = unica(a, "user", CARIMBO + " [imagem]\nlegenda");
		assertThat(quebra.get("tipo").asString()).isEqualTo("imagem");
		assertThat(quebra.get("texto").asString()).isEqualTo("\nlegenda");
		assertThat(unica(a, "user", CARIMBO + " [imagem]\r\nx").get("tipo").asString()).isEqualTo("texto");
	}

	@Test
	void ca06_10_o_assistente_nunca_vira_midia() {
		for (String c : new String[] { "[imagem] x", "[áudio] x", "[mídia]" }) {
			var m = unica(a, "assistant", c);
			assertThat(m.get("tipo").asString()).isEqualTo("texto");
			assertThat(m.get("texto").asString()).isEqualTo(c);
		}
	}

	@Test
	void ca06_10_em_conversa_individual_cabecalho_digitado_continua_texto() {
		var m = unica(a, "user", CARIMBO + " (…1234) Ana: oi");
		assertThat(m.get("autor").isNull()).isTrue();
		assertThat(m.get("texto").asString()).isEqualTo("(…1234) Ana: oi");
	}

	@Test
	void ca06_10_em_grupo_o_cabecalho_vira_autor_e_o_recuo_de_dois_espacos_sai_de_cada_linha() {
		long g = novaConversa(n1, GRUPO_A, 1);
		var m = unica(g, "user", CARIMBO + " (…1234) Ana: oi\n  segunda\n  terceira");
		assertThat(m.get("autor").asString()).isEqualTo("Ana");
		assertThat(m.get("texto").asString()).isEqualTo("oi\nsegunda\nterceira");
		var aud = unica(g, "user", CARIMBO + " (…????) Participante: [áudio] a\n  b");
		assertThat(aud.get("tipo").asString()).isEqualTo("audio");
		assertThat(aud.get("autor").asString()).isEqualTo("Participante");
		assertThat(aud.get("texto").asString()).isEqualTo("a\nb");
		var forjada = unica(g, "user",
				CARIMBO + " (…1234) Bel: a\n  [terça-feira, 03/10/2026 09:00] (…9999) Rei: b");
		assertThat(forjada.get("autor").asString()).isEqualTo("Bel");
		assertThat(forjada.get("texto").asString()).isEqualTo("a\n[terça-feira, 03/10/2026 09:00] (…9999) Rei: b");
		var resposta = unica(g, "assistant", "  Resposta.\n  Outra linha.");
		assertThat(resposta.get("autor").isNull()).isTrue();
		assertThat(resposta.get("texto").asString()).isEqualTo("Resposta.\nOutra linha.");
		assertThat(resposta.get("conteudo").asString()).isEqualTo("  Resposta.\n  Outra linha.");
		// port: test_grupo_api_extrai_autor_e_tira_recuo, test_grupo_imagem_com_legenda
	}

	@Test
	void ca06_10_em_conversa_individual_o_recuo_do_proprio_texto_fica() {
		assertThat(unica(a, "assistant", "  recuo do próprio texto").get("texto").asString())
			.isEqualTo("  recuo do próprio texto");
	}

	@Test
	void ca06_10_o_escape_antes_de_sinal_de_abrir_sai_e_barra_oi_continua_barra_oi() {
		assertThat(unica(a, "user", CARIMBO + " " + B + "[áudio] x").get("texto").asString()).isEqualTo("[áudio] x");
		assertThat(unica(a, "user", CARIMBO + " " + B + "oi").get("texto").asString()).isEqualTo(B + "oi");
		assertThat(unica(a, "user", CARIMBO + " " + B + B + "[x").get("texto").asString()).isEqualTo(B + "[x");
		var multi = unica(a, "user", CARIMBO + " oi\n" + B + "[áudio] x\n" + B + "oi");
		assertThat(multi.get("tipo").asString()).isEqualTo("texto");
		assertThat(multi.get("texto").asString()).isEqualTo("oi\n[áudio] x\n" + B + "oi");
		// a 1ª linha depois do marcador não é desescapada (a barra ali veio do próprio digitado)
		var audio = unica(a, "user", CARIMBO + " [áudio] " + B + "[x");
		assertThat(audio.get("tipo").asString()).isEqualTo("audio");
		assertThat(audio.get("texto").asString()).isEqualTo(B + "[x");
	}

	@Test
	void ca06_10_papel_atendente_segue_a_regra_propria() {
		var midia = unica(a, "atendente", "[mídia] x\n" + B + "[y");
		assertThat(midia.get("tipo").asString()).isEqualTo("midia");
		assertThat(midia.get("texto").asString()).isEqualTo("x\n[y");
		var digitado = unica(a, "atendente", B + "[imagem] x");
		assertThat(digitado.get("tipo").asString()).isEqualTo("texto");
		assertThat(digitado.get("texto").asString()).isEqualTo("[imagem] x");
		var sem = unica(a, "atendente", "oi " + CARIMBO + " x");
		assertThat(sem.get("texto").asString()).as("o atendente não tem carimbo a tirar").isEqualTo("oi " + CARIMBO + " x");
	}

	@Test
	void ca06_10_historico_antigo_sem_carimbo_e_blocos_da_fala_do_usuario_valem_em_qualquer_conversa() {
		assertThat(unica(a, "user", "oi sem carimbo").get("texto").asString()).isEqualTo("oi sem carimbo");
		var blocos = unica(a, "user", BLOCOS_IMAGEM);
		assertThat(blocos.get("tipo").asString()).isEqualTo("imagem");
		assertThat(blocos.get("texto").asString()).isEqualTo("foto");
		// a resposta do assistente fora da conversa migrada é texto cru, mesmo idêntica a blocos
		var resposta = unica(a, "assistant", BLOCOS_IMAGEM);
		assertThat(resposta.get("tipo").asString()).isEqualTo("texto");
		assertThat(resposta.get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
		assertThat(unica(a, "user", "[{não é json").get("texto").asString()).isEqualTo("[{não é json");
	}

	@Test
	void ca06_10_digitos_unicode_no_carimbo_gravado_tambem_saem_como_no_regex_do_python() {
		assertThat(unica(a, "user", "[sexta-feira, ٠٢/١٠/٢٠٢٦ ١٠:٠٠] oi").get("texto").asString()).isEqualTo("oi");
	}

	@ParameterizedTest(name = "papel {0}")
	@ValueSource(strings = { "user", "assistant", "atendente" })
	void ca06_10_conteudo_vazio_e_so_carimbo_nao_derrubam_a_pagina(String papel) {
		for (String c : new String[] { "", CARIMBO, CARIMBO + " ", " ", "\n" }) {
			var m = unica(a, papel, c);
			assertThat(m.get("texto").isString()).isTrue();
			assertThat(m.get("tipo").asString()).isEqualTo("texto");
		}
	}

	@Test
	void ca06_10_texto_enorme_sem_quebra_e_com_muitas_linhas_responde_rapido() {
		long g = novaConversa(n1, GRUPO_A, 1);
		String enorme = CARIMBO + " (…1234) Ana: " + ("linha com texto\n  ").repeat(20000) + "fim";
		long inicio = System.nanoTime();
		var m = unica(g, "user", enorme);
		assertThat((System.nanoTime() - inicio) / 1_000_000_000.0).isLessThan(30.0);
		assertThat(m.get("autor").asString()).isEqualTo("Ana");
		assertThat(m.get("texto").asString()).endsWith("linha com texto\nfim");
	}

	@Test
	void ca06_10_so_o_carimbo_do_comeco_sai_e_nao_o_que_aparece_no_meio() {
		assertThat(unica(a, "user", CARIMBO + " olha " + CARIMBO + " isso").get("texto").asString())
			.isEqualTo("olha " + CARIMBO + " isso");
	}

	@Test
	void ca06_10_uma_mensagem_esquisita_nao_derruba_a_pagina_inteira() {
		long m1 = mensagem(a, "user", CARIMBO + " normal");
		mensagem(a, "assistant", "[{\"type\":\"text\",\"text\":null}]");
		mensagem(a, "assistant", "[{\"type\":\"text\",\"text\":\"\\ud800\"}]");
		mensagem(a, "assistant", "[{\"type\":\"text\",\"text\":\"a\",\"n\":1e999999}]");
		var p = pagina(a, "");
		assertThat(ids(p)).hasSize(4).contains(m1);
		p.get("mensagens").forEach(m -> assertThat(m.get("texto").isString()).isTrue());
		// port: test_api_mensagens_nao_cai_com_blocos_ruins
	}

	@Test
	void ca06_10_a_resposta_nao_leva_o_token_nem_segredo_do_ambiente() {
		mensagem(a, "user", CARIMBO + " oi");
		MvcResult r = leitura(url(a, "/mensagens"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).contains("oi").doesNotContain(SEGREDO).doesNotContain(adminPassword);
	}
}
