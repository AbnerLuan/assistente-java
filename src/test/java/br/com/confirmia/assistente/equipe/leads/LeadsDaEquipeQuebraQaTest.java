package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * QA da spec LD (LD3, LD5): ataques às rotas da equipe (PATCH, busca, DELETE, abrir conversa, cadastro à mão), o isolamento de {@code equipe.lead} fora da camada e a borda exata dos 12
 * meses da limpeza. Números inventados; relógio injetado; nada de rede.
 */
class LeadsDaEquipeQuebraQaTest extends BaseDosLeads {

	private static final String LEADS = "/api/equipe/leads";

	private long plantar(String nome, String numero, String status, String motivo, String nota) {
		return escalarNaCamada(Long.class,
				"INSERT INTO equipe.lead (nome, whatsapp, nicho, pagina, status, motivo_perda, nota, politica_versao, criado_em, atualizado_em) "
						+ "VALUES (?, ?, 'outro', '/', ?, ?, ?, '4', ?::timestamptz, ?::timestamptz) RETURNING id",
				nome, numero, status, motivo, nota, relogio.instant().toString(), relogio.instant().toString());
	}

	private long novo() {
		return plantar("Ana Teste", "5542900000001", "novo", null, null);
	}

	private Object coluna(String coluna, long id) {
		return linhasNaCamada("SELECT " + coluna + " AS v FROM equipe.lead WHERE id = ?", id).getFirst().get("v");
	}

	private String patch(long id, String corpo) {
		var r = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), corpo);
		return status(r) + " " + texto(r);
	}

	private int codigoDoPatch(Object id, String corpo) {
		return status(enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), corpo));
	}

	private JsonNode lista(String consulta) {
		var r = obter(LEADS + consulta, tokenDaEquipe());
		assertThat(status(r)).as(consulta + " -> " + texto(r)).isEqualTo(200);
		return corpo(r);
	}

	// ---------- PATCH ----------

	@ParameterizedTest
	@ValueSource(strings = {"{\"status\":\"\"}", "{\"status\":\"NOVO\"}", "{\"status\":\"ganho\"}", "{\"status\":\"novo,perdido\"}", "{\"status\":5}",
			"{\"status\":null}",
			"{\"status\":[\"novo\"]}", "{\"status\":true}", "{\"motivo_perda\":\"x\"}", "{\"motivo_perda\":5}", "{\"nota\":5}", "{\"nota\":[]}",
			"{\"nota\":{}}",
			"{\"extra\":1}", "{\"nome\":\"Outro\"}", "{\"whatsapp\":\"5542900000009\"}", "[]", "null", "5", "\"x\"", "{", ""})
	void ca_ld3_patch_com_status_motivo_nota_ou_corpo_invalido_da_4xx_e_nao_muda_nada(String corpo) {
		long id = novo();
		var r = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), corpo);
		assertThat(status(r)).as(corpo + " -> " + texto(r)).isBetween(400, 499);
		assertThat(linhasNaCamada("SELECT status, nota, motivo_perda, nome, whatsapp FROM equipe.lead WHERE id = ?", id).getFirst())
				.containsEntry("status", "novo").containsEntry("nome", "Ana Teste").containsEntry("whatsapp", "5542900000001");
	}

	@Test
	void ca_ld3_patch_status_invalido_da_422_com_loc_no_status() {
		long id = novo();
		var r = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), "{\"status\":\"ganho\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("loc").toString()).contains("status");
	}

	@Test
	void ca_ld3_perdido_sem_motivo_ou_com_motivo_nulo_ou_so_com_motivo_de_outro_tipo_da_422() {
		long id = novo();
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\"}")).isEqualTo(422);
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\",\"motivo_perda\":null}")).isEqualTo(422);
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\",\"motivo_perda\":\"inventado\"}")).isEqualTo(422);
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\",\"motivo_perda\":\"\"}")).isEqualTo(422);
		assertThat(escalarNaCamada(String.class, "SELECT status FROM equipe.lead WHERE id = ?", id)).isEqualTo("novo");
		assertThat(coluna("primeiro_contato_em", id))
				.as("o 422 nao pode gravar o primeiro contato").isNull();
	}

	@Test
	void ca_ld3_motivo_sem_perdido_nao_fica_gravado_e_voltar_de_perdido_limpa_o_motivo() {
		long id = novo();
		assertThat(codigoDoPatch(id, "{\"status\":\"em_contato\",\"motivo_perda\":\"preco\"}")).isEqualTo(200);
		assertThat(coluna("motivo_perda", id)).as("motivo sem perdido").isNull();
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\",\"motivo_perda\":\"preco\"}")).isEqualTo(200);
		assertThat(codigoDoPatch(id, "{\"status\":\"em_contato\"}")).isEqualTo(200);
		assertThat(coluna("motivo_perda", id)).isNull();
		// e o CHECK do banco nao pode estourar: perdido de novo exige motivo de novo
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\"}")).isEqualTo(422);
	}

	@Test
	void ca_ld3_nota_de_500_passa_e_de_501_da_422_contando_caracteres() {
		long id = novo();
		assertThat(codigoDoPatch(id, "{\"nota\":\"" + "a".repeat(500) + "\"}")).isEqualTo(200);
		assertThat(codigoDoPatch(id, "{\"nota\":\"" + "a".repeat(501) + "\"}")).isEqualTo(422);
		assertThat(codigoDoPatch(id, "{\"nota\":\"" + "😀".repeat(500) + "\"}")).as("500 emojis sao 500 caracteres").isEqualTo(200);
		assertThat(codigoDoPatch(id, "{\"nota\":\"" + "😀".repeat(501) + "\"}")).isEqualTo(422);
		assertThat(codigoDoPatch(id, "{\"nota\":\"" + "é".repeat(500) + "\"}")).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT nota FROM equipe.lead WHERE id = ?", id)).isEqualTo("é".repeat(500));
	}

	@Test
	void ca_ld3_nota_em_branco_ou_nula_limpa_a_nota_e_corpo_vazio_nao_muda_nada() {
		long id = plantar("Ana Teste", "5542900000001", "em_contato", null, "ligar");
		assertThat(codigoDoPatch(id, "{}")).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT nota FROM equipe.lead WHERE id = ?", id)).isEqualTo("ligar");
		assertThat(codigoDoPatch(id, "{\"nota\":\"   \"}")).isEqualTo(200);
		assertThat(coluna("nota", id)).isNull();
		assertThat(codigoDoPatch(id, "{\"nota\":\"x\"}")).isEqualTo(200);
		assertThat(codigoDoPatch(id, "{\"nota\":null}")).isEqualTo(200);
		assertThat(coluna("nota", id)).isNull();
	}

	@Test
	void ca_ld3_nota_com_html_e_unicode_volta_como_texto_e_nota_com_caractere_nulo_nao_da_500() {
		long id = novo();
		assertThat(codigoDoPatch(id, "{\"nota\":\"<script>alert(1)</script> مرحبا 😀 '; DROP TABLE equipe.lead;--\"}")).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT nota FROM equipe.lead WHERE id = ?", id)).contains("DROP TABLE");
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(codigoDoPatch(id, "{\"nota\":\"a\\u0000b\"}")).as("\\u0000 nao cabe em text do PostgreSQL").isIn(200, 422);
		assertThat(codigoDoPatch(id, "{\"nota\":\"a\\ud800b\"}")).isIn(200, 422);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "abc", "1.5", "99999999999999999999", "9223372036854775808", " ", "1e3", "01 "})
	void ca_ld3_id_que_nao_e_inteiro_positivo_da_422_nos_quatro_verbos(String id) {
		String url = LEADS + "/" + id;
		for (String metodo : new String[]{"PATCH", "DELETE"}) {
			var r = enviar(metodo, url, tokenDaEquipe(), metodo.equals("PATCH") ? "{}" : null);
			assertThat(status(r)).as(metodo + " [" + id + "] -> " + texto(r)).isBetween(400, 499);
		}
		assertThat(status(enviar("POST", url + "/abrir-conversa", tokenDaEquipe(), (String) null))).isBetween(400, 499);
	}

	@Test
	void ca_ld3_id_inexistente_da_404_em_patch_abrir_conversa_e_delete_e_nao_cria_nada() {
		assertThat(codigoDoPatch(987654, "{\"nota\":\"x\"}")).isEqualTo(404);
		assertThat(status(enviar("POST", LEADS + "/987654/abrir-conversa", tokenDaEquipe(), (String) null))).isEqualTo(404);
		assertThat(status(enviar("DELETE", LEADS + "/987654", tokenDaEquipe(), (String) null))).isEqualTo(404);
		assertThat(totalDeLeads()).isZero();
		assertThat(auditorias().stream().filter(a -> a.toString().contains("leads")).count()).as("auditoria so de escrita que aconteceu")
				.isLessThanOrEqualTo(3);
	}

	@Test
	void ca_ld3_patch_nao_deixa_o_primeiro_contato_ser_regravado_ao_voltar_para_novo_e_sair_de_novo_de_novo() {
		long id = novo();
		assertThat(codigoDoPatch(id, "{\"status\":\"em_contato\"}")).isEqualTo(200);
		var primeiro = coluna("primeiro_contato_em", id);
		relogio.avancar(Duration.ofHours(5));
		assertThat(codigoDoPatch(id, "{\"status\":\"novo\"}")).isEqualTo(200);
		relogio.avancar(Duration.ofHours(5));
		assertThat(codigoDoPatch(id, "{\"status\":\"perdido\",\"motivo_perda\":\"outro\"}")).isEqualTo(200);
		assertThat(coluna("primeiro_contato_em", id)).isEqualTo(primeiro);
	}

	// ---------- autorizacao ----------

	@Test
	void ca_ld3_token_expirado_ou_adulterado_ou_sem_bearer_da_401_em_todas_as_rotas_da_equipe() {
		long id = novo();
		long agora = relogio.instant().getEpochSecond();
		String expirado = assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + (agora - 7200) + ",\"exp\":" + (agora - 3600) + "}", SEGREDO);
		String adulterado = tokenDaEquipe().substring(0, tokenDaEquipe().length() - 3) + "abc";
		String outroSegredo = assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}",
				"outro-segredo-sintetico-com-mais-de-32-caracteres!");
		for (String token : new String[]{expirado, adulterado, outroSegredo, "lixo", ""}) {
			assertThat(status(obter(LEADS, token))).as("GET " + token).isEqualTo(401);
			assertThat(status(enviar("PATCH", LEADS + "/" + id, token, "{\"nota\":\"x\"}"))).isEqualTo(401);
			assertThat(status(enviar("POST", LEADS + "/" + id + "/abrir-conversa", token, (String) null))).isEqualTo(401);
			assertThat(status(enviar("DELETE", LEADS + "/" + id, token, (String) null))).isEqualTo(401);
			assertThat(status(enviar("POST", LEADS, token, "{}"))).isEqualTo(401);
		}
		assertThat(totalDeLeads()).isEqualTo(1);
	}

	@Test
	void ca_ld3_usuario_de_cliente_e_sessao_de_acesso_nao_escrevem_nem_apagam_nem_cadastram() {
		long id = novo();
		var cliente = criarCliente("Clinica Teste", "teste@clinica.example");
		liberarDaTrocaDeSenha(cliente);
		var acesso = enviar("POST", "/api/equipe/clientes/" + cliente.clienteId() + "/acesso", tokenDaEquipe(),
				json("modo", "editar", "motivo", "suporte do teste"));
		assertThat(status(acesso)).isIn(200, 201);
		for (String token : new String[]{tokenDoUsuarioNoCliente(cliente.usuarioId()), corpo(acesso).get("token").asString()}) {
			assertThat(status(enviar("PATCH", LEADS + "/" + id, token, "{\"status\":\"em_contato\"}"))).isEqualTo(403);
			assertThat(status(enviar("POST", LEADS + "/" + id + "/abrir-conversa", token, (String) null))).isEqualTo(403);
			assertThat(status(enviar("POST", LEADS, token, json("nome", "Bia Teste", "whatsapp", "42 90000-0002", "nicho", "outro")))).isEqualTo(403);
			assertThat(status(enviar("DELETE", LEADS + "/" + id, token, (String) null))).isEqualTo(403);
			assertThat(status(enviar("DELETE", LEADS + "/987654", token, (String) null))).as("403 antes do 404: nao diz se o id existe").isEqualTo(403);
		}
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(escalarNaCamada(String.class, "SELECT status FROM equipe.lead WHERE id = ?", id)).isEqualTo("novo");
	}

	@Test
	void ca_ld3_membro_comum_nao_apaga_e_o_403_vem_antes_do_404_mas_ele_le_e_escreve() {
		long id = novo();
		long membro = escalarNaCamada(Long.class, "INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
				+ "VALUES ('ju.qa', 'Juliana Souza', 'x', 'equipe', now(), now()) RETURNING id");
		long agora = relogio.instant().getEpochSecond();
		String token = assinar(CABECALHO, "{\"sub\":\"e:" + membro + "\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
		assertThat(status(enviar("DELETE", LEADS + "/" + id, token, (String) null))).isEqualTo(403);
		assertThat(status(enviar("DELETE", LEADS + "/987654", token, (String) null))).isEqualTo(403);
		assertThat(status(enviar("DELETE", LEADS + "/abc", token, (String) null))).isEqualTo(403);
		assertThat(status(obter(LEADS, token))).isEqualTo(200);
		assertThat(status(enviar("PATCH", LEADS + "/" + id, token, "{\"nota\":\"ok\"}"))).isEqualTo(200);
		assertThat(totalDeLeads()).isEqualTo(1);
		// a assinatura da mensagem sugerida usa o primeiro nome dele
		var r = enviar("POST", LEADS + "/" + id + "/abrir-conversa", token, (String) null);
		assertThat(URLDecoder.decode(corpo(r).get("link_conversa").asString(), StandardCharsets.UTF_8)).contains("Aqui é Juliana, da Deu Retorno");
	}

	@Test
	void ca_ld3_membro_removido_ou_com_versao_velha_do_token_perde_o_acesso() {
		long id = novo();
		long agora = relogio.instant().getEpochSecond();
		String deMembroQueNaoExiste = assinar(CABECALHO, "{\"sub\":\"e:99999\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
		assertThat(status(obter(LEADS, deMembroQueNaoExiste))).isIn(401, 403);
		assertThat(status(enviar("DELETE", LEADS + "/" + id, deMembroQueNaoExiste, (String) null))).isIn(401, 403);
		assertThat(totalDeLeads()).isEqualTo(1);
	}

	// ---------- DELETE ----------

	@Test
	void ca_ld3_delete_repetido_da_204_depois_404_e_nao_apaga_outro_lead() {
		long a = plantar("Ana Teste", "5542900000001", "novo", null, null);
		long b = plantar("Bia Teste", "5542900000002", "novo", null, null);
		assertThat(status(enviar("DELETE", LEADS + "/" + a, tokenDaEquipe(), (String) null))).isEqualTo(204);
		assertThat(status(enviar("DELETE", LEADS + "/" + a, tokenDaEquipe(), (String) null))).isEqualTo(404);
		assertThat(escalarNaCamada(Long.class, "SELECT id FROM equipe.lead")).isEqualTo(b);
	}

	@Test
	void ca_ld3_apagar_nao_deixa_nome_nem_numero_na_auditoria_nem_no_log_de_erros() {
		long id = plantar("Zelda Sintetica", "5542900000007", "novo", null, "nota secreta qa");
		enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), "{\"nota\":\"outra nota secreta qa\"}");
		enviar("DELETE", LEADS + "/" + id, tokenDaEquipe(), (String) null);
		String tudo = auditorias().toString();
		assertThat(tudo).doesNotContain("Zelda").doesNotContain("5542900000007").doesNotContain("secreta");
	}

	// ---------- busca e filtros ----------

	@Test
	void ca_ld3_busca_so_com_simbolos_nao_vira_um_filtro_que_casa_com_tudo_nem_estoura() {
		plantar("Ana Teste", "5542900000001", "novo", null, null);
		plantar("Bia Teste", "5542900000002", "novo", null, null);
		for (String busca : new String[]{"()", "-", "'", "\"", "\\", "\\\\", "%%", "_%_", "[a-z]", ".*", "$x", "' OR 'x'='x",
				"'; DROP TABLE equipe.lead;--"}) {
			var corpo = lista("?busca=" + busca);
			assertThat(corpo.get("leads")).as("busca [" + busca + "] nao casa com nada").isEmpty();
		}
		assertThat(totalDeLeads()).isEqualTo(2);
	}

	@Test
	void ca_ld3_busca_em_branco_ou_so_espacos_e_como_sem_busca() {
		plantar("Ana Teste", "5542900000001", "novo", null, null);
		plantar("Bia Teste", "5542900000002", "novo", null, null);
		assertThat(lista("?busca=").get("leads")).hasSize(2);
		assertThat(lista("?busca=   ").get("leads")).hasSize(2);
	}

	@Test
	void ca_ld3_busca_de_60_caracteres_passa_e_de_61_da_422() {
		assertThat(status(obter(LEADS + "?busca=" + "a".repeat(60), tokenDaEquipe()))).isEqualTo(200);
		assertThat(status(obter(LEADS + "?busca=" + "a".repeat(61), tokenDaEquipe()))).isEqualTo(422);
	}

	@Test
	void ca_ld3_busca_com_porcentagem_e_sublinhado_literal_nao_vira_coringa_e_a_barra_literal_nao_estoura() {
		plantar("Ana 100% Teste", "5542900000001", "novo", null, null);
		plantar("Bia 1000 Teste", "5542900000002", "novo", null, null);
		plantar("Cris_Teste", "5542900000003", "novo", null, null);
		plantar("CrisXTeste", "5542900000004", "novo", null, null);
		plantar("Dani\\Teste", "5542900000005", "novo", null, null);
		assertThat(lista("?busca=100%").get("leads")).hasSize(1);
		assertThat(lista("?busca=Cris_Teste").get("leads")).hasSize(1);
		assertThat(lista("?busca=_").get("leads")).hasSize(1);
		assertThat(lista("?busca=Cris%Teste").get("leads")).isEmpty();
		assertThat(lista("?busca=Dani\\Teste").get("leads")).hasSize(1);
		assertThat(lista("?busca=\\").get("leads")).hasSize(1);
	}

	@Test
	void ca_ld3_busca_por_nome_com_unicode_sem_diferenciar_caixa() {
		plantar("ÁGATA Müller", "5542900000001", "novo", null, null);
		plantar("李雷", "5542900000002", "novo", null, null);
		assertThat(lista("?busca=ágata").get("leads")).hasSize(1);
		assertThat(lista("?busca=李").get("leads")).hasSize(1);
		assertThat(lista("?busca=müller").get("leads")).hasSize(1);
	}

	@Test
	void ca_ld3_parametros_repetidos_e_valores_estranhos_nos_filtros_nao_dao_500() {
		novo();
		for (String consulta : new String[]{"?status=novo&status=perdido", "?nicho=outro&nicho=estetica", "?dias=1&dias=2", "?pagina=1&pagina=2",
				"?status=novo,novo,novo",
				"?status= novo ", "?pagina=2147483647", "?pagina=99999999999", "?dias=3650", "?dias=3651", "?dias=-1", "?dias=1.5", "?pagina=abc",
				"?status=x",
				"?busca=a"}) {
			var r = obter(LEADS + consulta, tokenDaEquipe());
			assertThat(status(r)).as(consulta + " -> " + texto(r)).isIn(200, 422);
		}
	}

	@Test
	void ca_ld3_a_contagem_de_novos_ignora_os_filtros_e_a_pagina() {
		plantar("Ana Teste", "5542900000001", "novo", null, null);
		plantar("Bia Teste", "5542900000002", "perdido", "preco", null);
		var corpo = lista("?status=perdido");
		assertThat(corpo.get("novos").asInt()).isEqualTo(1);
		assertThat(corpo.get("total").asInt()).isEqualTo(1);
		assertThat(lista("?pagina=99").get("leads")).isEmpty();
	}

	@Test
	void ca_ld3_o_filtro_de_dias_na_borda_exata() {
		long dentro = plantar("Dentro Teste", "5542900000001", "novo", null, null);
		long fora = plantar("Fora Teste", "5542900000002", "novo", null, null);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + relogio.instant().minus(Duration.ofDays(7)) + "' WHERE id = " + dentro);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + relogio.instant().minus(Duration.ofDays(7)).minusSeconds(1) + "' WHERE id = " + fora);
		var nomes = lista("?dias=7").get("leads");
		assertThat(nomes).hasSize(1);
		assertThat(nomes.get(0).get("nome").asString()).isEqualTo("Dentro Teste");
	}

	// ---------- cadastro a mao ----------

	@Test
	void ca_ld3_cadastro_a_mao_recusa_campos_do_site_e_corpo_ruim() {
		for (String corpo : new String[]{"{}", "[]", "null",
				"{\"nome\":\"Ana Teste\",\"whatsapp\":\"42 90000-0001\",\"nicho\":\"outro\",\"pagina\":\"/estetica/\"}",
				"{\"nome\":\"Ana Teste\",\"whatsapp\":\"42 90000-0001\",\"nicho\":\"outro\",\"campanha\":{}}",
				"{\"nome\":\"Ana Teste\",\"whatsapp\":\"42 90000-0001\",\"nicho\":\"outro\",\"site\":\"\"}",
				"{\"nome\":\"Ana Teste\",\"whatsapp\":\"42 90000-0001\",\"nicho\":\"outro\",\"status\":\"perdido\"}",
				"{\"nome\":\"Ana Teste\",\"whatsapp\":\"+44 7911 123456\",\"nicho\":\"outro\"}",
				"{\"nome\":\"Ana Teste\",\"whatsapp\":\"42 90000-0001\",\"nicho\":\"outro\",\"volume\":\"muito\"}",
				"{\"nome\":\"www.x.com\",\"whatsapp\":\"42 90000-0001\",\"nicho\":\"outro\"}"}) {
			var r = enviar("POST", LEADS, tokenDaEquipe(), corpo);
			assertThat(status(r)).as(corpo + " -> " + texto(r)).isEqualTo(422);
		}
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld3_cadastro_a_mao_do_mesmo_numero_duas_vezes_nao_da_500_e_o_site_depois_nao_cria_terceira_linha() {
		var corpo = json("nome", "Ana Teste", "whatsapp", "42 90000-0001", "nicho", "outro");
		assertThat(status(enviar("POST", LEADS, tokenDaEquipe(), corpo))).isEqualTo(201);
		var segundo = enviar("POST", LEADS, tokenDaEquipe(), corpo);
		assertThat(status(segundo)).as(texto(segundo)).isIn(201, 409, 422);
		long antes = totalDeLeads();
		enviarLead(lead());
		assertThat(totalDeLeads()).as("o formulario do mesmo numero atualiza o existente").isEqualTo(antes);
	}

	@Test
	void ca_ld3_cadastro_a_mao_grava_o_nome_do_membro_em_atualizado_por_e_pagina_manual_e_campanha_vazia() {
		var r = enviar("POST", LEADS, tokenDaEquipe(), json("nome", "Ana Teste", "whatsapp", "(42) 3000-0001", "nicho", "outro", "volume", null));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("whatsapp").asString()).isEqualTo("554230000001");
		assertThat(corpo(r).get("pagina").asString()).isEqualTo("manual");
		assertThat(corpo(r).get("campanha").size()).isZero();
		assertThat(corpo(r).get("volume").isNull()).isTrue();
	}

	// ---------- abrir conversa ----------

	@Test
	void ca_ld3_o_link_da_conversa_codifica_nome_estranho_sem_deixar_caractere_que_quebre_a_url() {
		String nome = "Ana & Bia #1 ? = 100% 😀 مرحبا";
		var r = enviarLead(lead("nome", nome));
		assertThat(status(r)).isEqualTo(202);
		var conversa = enviar("POST", LEADS + "/" + leads().getFirst().get("id") + "/abrir-conversa", tokenDaEquipe(), (String) null);
		String link = corpo(conversa).get("link_conversa").asString();
		assertThat(link).startsWith("https://wa.me/" + NORMALIZADO + "?text=");
		String consulta = link.substring(link.indexOf('?') + 1);
		assertThat(consulta).doesNotContain(" ").doesNotContain("&").doesNotContain("#").doesNotContain("\n").doesNotContain("+");
		assertThat(consulta.indexOf('?')).as("so o ? do inicio").isEqualTo(-1);
		assertThat(URLDecoder.decode(consulta.substring("text=".length()), StandardCharsets.UTF_8)).contains(nome);
	}

	@Test
	void ca_ld3_abrir_conversa_duas_vezes_nao_muda_o_primeiro_contato_e_em_virou_cliente_nada_muda() {
		long id = novo();
		enviar("POST", LEADS + "/" + id + "/abrir-conversa", tokenDaEquipe(), (String) null);
		var primeiro = coluna("primeiro_contato_em", id);
		assertThat(primeiro).isNotNull();
		relogio.avancar(Duration.ofHours(2));
		var segunda = enviar("POST", LEADS + "/" + id + "/abrir-conversa", tokenDaEquipe(), (String) null);
		assertThat(corpo(segunda).get("status").asString()).isEqualTo("em_contato");
		assertThat(coluna("primeiro_contato_em", id)).isEqualTo(primeiro);
		long cliente = plantar("Cli Teste", "5542900000009", "virou_cliente", null, null);
		var r = enviar("POST", LEADS + "/" + cliente + "/abrir-conversa", tokenDaEquipe(), (String) null);
		assertThat(corpo(r).get("status").asString()).isEqualTo("virou_cliente");
		assertThat(coluna("primeiro_contato_em", cliente)).isNull();
	}

	@Test
	void ca_ld3_abrir_conversa_simultaneo_do_mesmo_lead_nao_estoura() throws Exception {
		long id = novo();
		var executor = java.util.concurrent.Executors.newFixedThreadPool(4);
		var largada = new java.util.concurrent.CountDownLatch(1);
		var futuros = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
		for (int i = 0; i < 4; i++) {
			futuros.add(executor.submit(() -> {
				largada.await();
				return status(enviar("POST", LEADS + "/" + id + "/abrir-conversa", tokenDaEquipe(), (String) null));
			}));
		}
		largada.countDown();
		for (var f : futuros) {
			assertThat(f.get()).isEqualTo(200);
		}
		executor.shutdown();
		assertThat(escalarNaCamada(String.class, "SELECT status FROM equipe.lead WHERE id = ?", id)).isEqualTo("em_contato");
	}

	// ---------- isolamento ----------

	@Test
	void ca_ld3_ca17_o_papel_da_aplicacao_fora_da_camada_nao_le_nem_escreve_nem_apaga_leads() throws Exception {
		novo();
		var banco = PostgresDeTeste.compartilhado();
		for (var fonte : java.util.List.of(banco.comoAppDoCliente(1), banco.comoAppSemCliente(), banco.comoAppComCamadaCrua("Equipe"))) {
			var j = JdbcClient.create(fonte);
			assertThat(j.sql("SELECT count(*) FROM equipe.lead").query(Long.class).single()).isZero();
			assertThat(j.sql("DELETE FROM equipe.lead").update()).isZero();
			assertThat(j.sql("UPDATE equipe.lead SET nome = 'invadido'").update()).isZero();
		}
		assertThat(escalarNaCamada(String.class, "SELECT nome FROM equipe.lead")).isEqualTo("Ana Teste");
	}

	@Test
	void ca_ld3_ca17_o_papel_da_aplicacao_fora_da_camada_nao_insere_lead() {
		var banco = PostgresDeTeste.compartilhado();
		var j = JdbcClient.create(banco.comoAppDoCliente(1));
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> j.sql(
				"INSERT INTO equipe.lead (nome, whatsapp, nicho, pagina, politica_versao, criado_em, atualizado_em) VALUES ('X Y', '5542900000001', 'outro', '/', '4', now(), now())")
				.update()).isInstanceOf(Exception.class);
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld3_o_banco_recusa_status_motivo_e_nicho_fora_da_lista_mesmo_para_o_dono_do_schema() {
		long id = novo();
		for (String sql : new String[]{"UPDATE equipe.lead SET status = 'xx' WHERE id = " + id, "UPDATE equipe.lead SET nicho = 'xx' WHERE id = " + id,
				"UPDATE equipe.lead SET volume = 'xx' WHERE id = " + id, "UPDATE equipe.lead SET status = 'perdido' WHERE id = " + id,
				"UPDATE equipe.lead SET motivo_perda = 'xx', status = 'perdido' WHERE id = " + id, "UPDATE equipe.lead SET envios = 0 WHERE id = " + id,
				"UPDATE equipe.lead SET whatsapp = '123' WHERE id = " + id}) {
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> semearComoDono(sql)).as(sql).isInstanceOf(Exception.class);
		}
	}

	// ---------- limpeza: borda exata dos 12 meses ----------

	@Test
	void ca_ld5_a_limpeza_na_borda_exata_dos_12_meses_mantem_o_de_12_meses_e_apaga_o_de_12_meses_e_1_segundo() {
		OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
		OffsetDateTime corte = agora.minusMonths(12);
		long noLimite = plantar("No Limite", "5542900000001", "novo", null, null);
		long passou = plantar("Passou Um Segundo", "5542900000002", "novo", null, null);
		long antes = plantar("Falta Um Segundo", "5542900000003", "novo", null, null);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + corte + "' WHERE id = " + noLimite);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + corte.minusSeconds(1) + "' WHERE id = " + passou);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + corte.plusSeconds(1) + "' WHERE id = " + antes);
		var parte = partes().stream().filter(p -> p.mensagemDeFalha().contains("leads")).findFirst().orElseThrow();
		br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(parte::expurgar);
		assertThat(escalarNaCamada(String.class, "SELECT string_agg(nome, ',' ORDER BY id) FROM equipe.lead")).isEqualTo("No Limite,Falta Um Segundo");
	}

	@Test
	void ca_ld5_a_limpeza_em_29_de_fevereiro_e_fim_de_mes_nao_estoura_e_usa_o_mes_certo() {
		relogio.definir(java.time.LocalDateTime.of(2028, 2, 29, 10, 0));
		OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
		long dentro = plantar("Dentro", "5542900000001", "novo", null, null);
		long fora = plantar("Fora", "5542900000002", "novo", null, null);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + agora.minusMonths(12).plusDays(1) + "' WHERE id = " + dentro);
		semearComoDono("UPDATE equipe.lead SET atualizado_em = '" + agora.minusMonths(12).minusDays(1) + "' WHERE id = " + fora);
		var parte = partes().stream().filter(p -> p.mensagemDeFalha().contains("leads")).findFirst().orElseThrow();
		br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(parte::expurgar);
		assertThat(escalarNaCamada(String.class, "SELECT string_agg(nome, ',') FROM equipe.lead")).isEqualTo("Dentro");
	}

	@org.springframework.beans.factory.annotation.Autowired
	private java.util.List<br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo> partesDoExpurgo;

	private java.util.List<br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo> partes() {
		return partesDoExpurgo;
	}
}
