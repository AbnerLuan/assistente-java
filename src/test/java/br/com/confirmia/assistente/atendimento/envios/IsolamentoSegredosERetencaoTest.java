package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA16.17 (isolamento por numero: garantia 3), CA16.18 (custo zero de IA), CA16.19 (nada sensivel em log, resposta ou banco) e CA16.20
 * (retencao e titular nas tabelas do lote: regressao da 12a e da 14). Portados de test_spec26_envio_massa.py (isolamento e leitura,
 * CA26.12, CA26.13 e CA26.14). Evolution so a falsa no loopback.
 */
class IsolamentoSegredosERetencaoTest extends BaseDoEnvioEmMassa {

	private static final String TOKEN_FALSO = "tk-falso-16";

	private List<Map<String, Object>> doLote(String tabela, long loteId) {
		return jdbc.sql("SELECT * FROM " + tabela + " WHERE " + (tabela.endsWith("lote") ? "id" : "lote_id") + " = ? ORDER BY 1")
			.param(loteId).query().listOfRows();
	}

	// --- CA16.17 ---

	@Test
	void ca16_17_dois_lotes_em_dois_numeros_cada_um_pela_sua_instancia_com_o_seu_texto() { // port: test_ca26_isolamento_dois_lotes_...
		long la = novoLote("numeros", tels(1, 2), "texto", "texto do A");
		long lb = novoLote("numero_id", numB, "numeros", tels(3, 4), "texto", "texto do B");
		for (int n = 0; n < 6; n++) {
			em(300);
		}
		assertThat(envios()).extracting(Enviado::instancia, e -> e.number().replaceAll("@.*$", ""), Enviado::text).containsExactlyInAnyOrder(
				org.assertj.core.groups.Tuple.tuple("atend-a", tel(1), "texto do A"), org.assertj.core.groups.Tuple.tuple("atend-a", tel(2), "texto do A"),
				org.assertj.core.groups.Tuple.tuple("atend-b", tel(3), "texto do B"), org.assertj.core.groups.Tuple.tuple("atend-b", tel(4), "texto do B"));
		assertThat(conversaDoPar(numA, tel(3))).isNull();
		assertThat(conversaDoPar(numB, tel(1))).isNull();
		assertThat(estadoDoLote(la)).isEqualTo("concluido");
		assertThat(estadoDoLote(lb)).isEqualTo("concluido");
		assertThat(verificacoes()).allSatisfy(v -> assertThat(v.startsWith("atend-a:" + tel(1)) || v.startsWith("atend-a:" + tel(2))
				|| v.startsWith("atend-b:" + tel(3)) || v.startsWith("atend-b:" + tel(4))).isTrue());
	}

	@Test
	void ca16_17_pausar_cancelar_e_desconectar_o_numero_a_nao_tocam_o_lote_de_b() { // port: test_ca26_isolamento_pausar_cancelar_...
		long la = novoLote("numeros", tels(1, 2));
		long lb = novoLote("numero_id", numB, "numeros", tels(1, 2));
		var loteB = doLote("atendimento_envio_lote", lb);
		var itensB = doLote("atendimento_envio_item", lb);
		numeroEstado(numA, "desconectado");
		acao(la, "pausar");
		acao(la, "cancelar");
		assertThat(doLote("atendimento_envio_lote", lb)).as("tabelas de B iguais antes e depois").isEqualTo(loteB);
		assertThat(doLote("atendimento_envio_item", lb)).isEqualTo(itensB);
		ciclo();
		assertThat(estados(lb)).containsExactly("enviado", "pendente");
		assertThat(estadoDoLote(lb)).isEqualTo("em_andamento");
		assertThat(estados(la)).containsExactly("cancelado", "cancelado");
		assertThat(instanciasDosEnvios()).containsExactly("atend-b");
	}

	@Test
	void ca16_17_falhas_seguidas_em_a_pausam_so_a_e_b_conclui() { // port: test_ca26_isolamento_falhas_de_um_numero_...
		for (int n = 1; n <= 7; n++) {
			evo.sendTextDoDestino(tel(n), "400");
		}
		long la = novoLote("numeros", tels(1, 7));
		long lb = novoLote("numero_id", numB, "numeros", tels(11, 17));
		for (int n = 0; n < 8; n++) {
			em(300);
		}
		assertThat(estadoDoLote(la)).isEqualTo("pausado");
		assertThat(lote(la).get("pausa_motivo")).isEqualTo("falhas_seguidas");
		assertThat(estadoDoLote(lb)).isEqualTo("concluido");
		assertThat(estados(lb)).containsOnly("enviado").hasSize(7);
		assertThat(l(lote(lb).get("falhas_seguidas"))).isZero();
	}

	@Test
	void ca16_17_o_teto_o_bloqueio_a_silenciada_e_o_lote_ativo_sao_por_numero() {
		var enviados = new ArrayList<String>();
		for (int n = 0; n < 500; n++) {
			enviados.add(String.format("55119%08d", n));
		}
		inserirLote(numA, "concluido", agoraMais(0), enviados, "enviado", agoraMais(0), null, null);
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00')")
			.params(numB, jidDe(tel(1))).update();
		long la = novoLote("numeros", List.of(tel(1)));
		long lb = novoLote("numero_id", numB, "numeros", List.of(tel(1), tel(2)));
		em(0);
		assertThat(estados(la)).as("teto de A cheio: nao sai").containsExactly("pendente");
		assertThat(itens(lb).get(0).get("estado")).as("bloqueio de B so vale em B").isEqualTo("pulado");
		assertThat(criar().status()).as("A tem lote ativo").isEqualTo(409);
		assertThat(criar("numero_id", numB).status()).as("B tem lote ativo").isEqualTo(409);
	}

	// --- CA16.18 ---

	@Test
	void ca16_18_custo_zero_de_ia_sem_uso_sem_responder_em_sem_pedido_sombra() { // port: test_ca26_12_o_envio_em_massa_nunca_chama_o_claude_...
		novoLote("numeros", tels(1, 3));
		for (int n = 0; n < 6; n++) {
			em(300);
		}
		assertThat(totalDeEnvios()).isEqualTo(3);
		assertThat(contar("uso", "")).isZero();
		assertThat(contar("atendimento_conversa", "responder_em IS NOT NULL")).isZero();
		assertThat(contar("atendimento_pedido", "")).isZero();
		assertThat(br.com.confirmia.assistente.agentes.PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(empresa.pedidos()).as("nada vai ao endpoint nem ao gateway da empresa").isEmpty();
	}

	@Test
	void ca16_18_nenhuma_classe_do_pacote_referencia_a_anthropic_a_empresa_nem_o_agendador() throws Exception { // port: test_ca26_12_trabalhador_nao_importa_o_cliente_da_anthropic_...
		var pasta = java.nio.file.Path.of("src/main/java/br/com/confirmia/assistente/atendimento/envios");
		assertThat(java.nio.file.Files.isDirectory(pasta)).isTrue();
		try (var arquivos = java.nio.file.Files.list(pasta)) {
			for (var arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String fonte = java.nio.file.Files.readString(arquivo);
				assertThat(fonte).as(arquivo.getFileName().toString()).doesNotContain("ClienteAnthropic").doesNotContain("EmpresaDoAtendimento")
					.doesNotContain("Agendador").doesNotContain("agentes.ClienteAnthropic");
			}
		}
	}

	// --- CA16.19 ---

	@Test
	void ca16_19_log_respostas_e_banco_sem_texto_telefone_token_nem_apikey() { // port: test_ca26_13_logs_respostas_e_banco_sem_texto_telefone_token_nem_chave
		String texto = "frase-secreta-do-qa-16 oferta exclusiva";
		evo.semWhatsapp(tel(4));
		evo.sendTextDoDestino(tel(1), "500"); // incerto
		evo.sendTextDoDestino(tel(2), "400"); // recusado
		Resp r = criar("texto", texto, "numeros", List.of(tel(1), tel(2), tel(3), tel(4), "(11) 99999-0001"), "nome", "nome-do-lote-16");
		assertThat(r.status()).isEqualTo(201);
		long id = r.json().path("id").asLong();
		for (int n = 0; n < 10; n++) {
			em(300);
		}
		assertThat(estados(id)).containsExactly("incerto", "falhou", "enviado", "pulado", "enviado");
		// um segundo lote com a Evolution fora na verificacao (o corpo do erro ecoa o pedido, a apikey e um QR)
		long id2 = novoLote("texto", texto, "numeros", tels(5, 9));
		evo.falhar("numeros", "500");
		em(300);
		acao(id2, "pausar");
		evo.curar("numeros");
		acao(id2, "retomar");
		acao(id2, "cancelar");
		var erros = List.of(criar("texto", texto, "numeros", List.of(tel(9)), "aceite", false),
				post(URL + "/previa", json(Map.of("numero_id", 1, "numeros", java.util.Collections.nCopies(2001, tel(1))))), acao(id2, "pausar"),
				criar("numeros", List.of("5511999990000" + "9".repeat(40))), criar("janela_inicio", "MARCA26JANELA"),
				criar("aceite", "MARCA26ACEITE"));
		for (Resp e : erros) {
			for (String proibido : List.of(texto, tel(1), tel(9), TOKEN_FALSO, EvolutionFalsa.CHAVE, "MARCA26JANELA", "MARCA26ACEITE", "5511999990000")) {
				assertThat(e.corpo()).as(proibido).doesNotContain(proibido);
			}
		}
		// o log: nada do texto, dos telefones, do token nem da apikey, EXCETO o jid no ERROR de falha do sendText da 08 (divergencia herdada,
		// D16 e pendencia 3 da spec 26 do Python): o teste confere que ele esta la, como o xfail do Python
		var linhas = log.linhas();
		var comJidDaFalha = linhas.stream().filter(l -> l.startsWith("ERROR ") && (l.contains(jidDe(tel(1))) || l.contains(jidDe(tel(2))))).toList();
		assertThat(comJidDaFalha).as("divergencia herdada: o ERROR do sendText leva o jid").isNotEmpty();
		var resto = linhas.stream().filter(l -> !comJidDaFalha.contains(l)).toList();
		String tudo = String.join("\n", resto);
		for (String proibido : List.of("frase-secreta", texto, tel(1), tel(2), tel(3), tel(4), TOKEN_FALSO, EvolutionFalsa.CHAVE, "99999", "nome-do-lote-16")) {
			assertThat(tudo).as(proibido).doesNotContain(proibido);
		}
		for (String tabela : List.of("painel_auditoria", "atendimento_evento", "mensagem_enviada")) {
			String linhasDaTabela = tabela(tabela).toString();
			for (String proibido : List.of("frase-secreta", tel(1), tel(2), TOKEN_FALSO)) {
				assertThat(linhasDaTabela).as(tabela + " " + proibido).doesNotContain(proibido);
			}
		}
		assertThat(tabela("atendimento_envio_lote").toString()).doesNotContain(EvolutionFalsa.CHAVE);
	}

	@Test
	void ca16_19_erro_de_validacao_nao_ecoa_o_input() { // port: test_ca26_13_erro_de_validacao_nao_ecoa_o_input
		Resp r = criar("numeros", List.of("5511999990000" + "9".repeat(40)));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("5511999990000").doesNotContain("\"input\"");
		r = criar("janela_inicio", "MARCA26JANELA");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("MARCA26JANELA");
		r = criar("aceite", "MARCA26ACEITE");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("MARCA26ACEITE");
		r = criar("numeros", List.of("1".repeat(41)));
		assertThat(r.corpo()).doesNotContain("1".repeat(41));
	}

	@Test
	void ca16_19_auditoria_registra_a_escrita_sem_corpo_nem_telefone() { // port: test_ca26_13_auditoria_registra_a_escrita_...
		long id = novoLote("texto", "auditoria-secreta-16");
		acao(id, "pausar");
		var linhas = auditoriaDoAtendimento();
		assertThat(linhas).extracting(a -> a.get("metodo") + " " + a.get("rota")).contains("POST /api/atendimento/envios",
				"POST /api/atendimento/envios/{id}/pausar");
		assertThat(linhas.toString()).doesNotContain("auditoria-secreta").doesNotContain(tel(1));
	}

	@Test
	void ca16_19_log_do_envio_bem_sucedido_so_tem_o_id_do_lote() {
		long id = novoLote("texto", "oferta-secreta-16");
		em(0);
		assertThat(log.tudo()).doesNotContain("oferta-secreta").doesNotContain(tel(1)).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(log.tem("INFO", "Envio em massa: lote " + id + " criado com 3 destinatário(s) no número " + numA)).isTrue();
	}

	// --- CA16.20 ---

	private static final LocalDateTime AGORA = LocalDateTime.of(2026, 10, 12, 4, 0, 0);

	private String txt(LocalDateTime t) {
		return t.withNano(0).format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss"));
	}

	@Test
	void ca16_20_expurgo_de_90_dias_apaga_lote_encerrado_com_os_itens_e_o_ativo_e_o_recente_ficam() { // port: test_ca26_14_expurgo_de_90_dias_...
		String velho = txt(AGORA.minusDays(91));
		String naBorda = txt(AGORA.minusDays(90));
		String recente = txt(AGORA.minusDays(89));
		long velhoId = inserirLote(numA, "concluido", velho, List.of(tel(1), tel(2)), "enviado", null, null, null);
		long cancelado = inserirLote(numA, "cancelado", velho, List.of(tel(3)), "cancelado", null, null, null);
		long borda = inserirLote(numA, "concluido", naBorda, List.of(tel(4)), "enviado", null, null, null);
		long recenteId = inserirLote(numB, "concluido", recente, List.of(tel(5)), "enviado", null, null, null);
		long ativoAntigo = inserirLote(numA, "em_andamento", null, List.of(tel(6)), "pendente", null, velho, null);
		long pausadoAntigo = inserirLote(numB, "pausado", null, List.of(tel(7)), "pendente", null, null, null);
		jdbc.sql("UPDATE atendimento_envio_lote SET criado_em = ? WHERE estado IN ('em_andamento','pausado')").param(velho).update();
		var r = retencao.expurgar(AGORA);
		assertThat(r.get("envios_em_massa")).isEqualTo(2L);
		var restantes = jdbc.sql("SELECT id FROM atendimento_envio_lote").query(Long.class).list();
		assertThat(restantes).containsExactlyInAnyOrder(borda, recenteId, ativoAntigo, pausadoAntigo);
		var comItens = jdbc.sql("SELECT DISTINCT lote_id FROM atendimento_envio_item").query(Long.class).list();
		assertThat(comItens).as("a cascata levou os itens").containsExactlyInAnyOrderElementsOf(restantes);
		assertThat(retencao.expurgar(AGORA).get("envios_em_massa")).isEqualTo(0L);
		assertThat(velhoId + cancelado).isPositive();
	}

	@Test
	void ca16_20_expurgo_com_banco_vazio_e_a_conversa_e_a_mensagem_ficam() { // port: test_ca26_14_expurgo_com_banco_vazio_...
		assertThat(retencao.expurgar(AGORA).get("envios_em_massa")).isEqualTo(0L);
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		Long c = conversaDoPar(numA, tel(1));
		assertThat(estadoDoLote(id)).isEqualTo("concluido");
		var depois = LocalDateTime.parse(s(lote(id).get("encerrado_em"))).plusDays(91);
		assertThat(retencao.expurgar(depois).get("envios_em_massa")).isEqualTo(1L);
		assertThat(contar("atendimento_envio_item", "")).isZero();
		assertThat(conversaDoPar(numA, tel(1))).isEqualTo(c);
		assertThat(mensagensDaConversa(c)).hasSize(1);
	}

	private long comPendente(long numeroId, String telefone) {
		return inserirLote(numeroId, "em_andamento", null, List.of(telefone), "pendente", null, agoraMais(0), null);
	}

	@Test
	void ca16_20_titular_apaga_item_pendente_sem_jid_com_o_nono_digito_a_mais_e_o_inverso() { // port: ..._com_o_nono_digito_a_mais, ..._o_inverso_...
		long l1 = comPendente(numA, "5531987654321");
		long outroTel = inserirLote(numA, "concluido", null, List.of("5531987654322", tel(1)), "pendente", null, null, null);
		long outroNumero = comPendente(numB, "5531987654321");
		var r = retencao.apagarTitular(numA, "553187654321@s.whatsapp.net");
		assertThat(r.get("conversas")).isEqualTo(0L);
		assertThat(itens(l1)).isEmpty();
		assertThat(itens(outroTel)).extracting(i -> i.get("telefone")).containsExactly("5531987654322", tel(1));
		assertThat(itens(outroNumero)).extracting(i -> i.get("telefone")).containsExactly("5531987654321");
		assertThat(lote(l1)).isNotNull();
		long l2 = comPendente(numA, "553127654321");
		long outro2 = comPendente(numB, "553127654321");
		retencao.apagarTitular(numA, "5531927654321@s.whatsapp.net");
		assertThat(itens(l2)).isEmpty();
		assertThat(itens(outro2)).hasSize(1);
	}

	@Test
	void ca16_20_titular_apaga_pelo_jid_do_item_em_varios_lotes() { // port: test_ca26_14_titular_apaga_pelo_jid_do_item_pulado_...
		long a = inserirLote(numA, "concluido", null, List.of(tel(1), tel(2)), "pulado", null, null, null);
		long b = inserirLote(numA, "concluido", null, List.of(tel(1)), "enviado", null, null, null);
		jdbc.sql("UPDATE atendimento_envio_item SET jid = ? WHERE lote_id = ? AND telefone = ?").params(jidDe(tel(1)), b, tel(1)).update();
		retencao.apagarTitular(numA, jidDe(tel(1)));
		assertThat(itens(a)).extracting(i -> i.get("telefone")).containsExactly(tel(2));
		assertThat(itens(b)).isEmpty();
	}

	@Test
	void ca16_20_titular_com_conversa_apaga_tudo_junto_e_o_outro_numero_fica() { // port: test_ca26_14_titular_com_conversa_apaga_tudo_junto_...
		long la = novoLote("numeros", tels(1, 2));
		long lb = novoLote("numero_id", numB, "numeros", List.of(tel(1)));
		ciclo();
		var r = retencao.apagarTitular(numA, jidDe(tel(1)));
		assertThat(r.get("conversas")).isEqualTo(1L);
		assertThat(itens(la)).extracting(i -> i.get("telefone")).containsExactly(tel(2));
		assertThat(itens(lb)).hasSize(1);
		assertThat(conversaDoPar(numB, tel(1))).isNotNull();
	}

	@Test
	void ca16_20_titular_pela_rota_delete_contatos_da_14() { // port: test_ca26_14_titular_pela_rota_delete_contatos
		long la = novoLote("numeros", tels(1, 2));
		Resp r = delete("/contatos/" + numA + "/" + jidDe(tel(1)));
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(itens(la)).extracting(i -> i.get("telefone")).containsExactly(tel(2));
	}

	@Test
	void ca16_20_titular_telefone_parecido_nao_apaga() { // port: test_ca26_14_titular_telefone_parecido_nao_apaga
		long l1 = comPendente(numA, "5531987654321");
		retencao.apagarTitular(numA, "553187654322@s.whatsapp.net");
		retencao.apagarTitular(numA, "5541987654321@s.whatsapp.net");
		retencao.apagarTitular(numA, "531987654321@s.whatsapp.net");
		assertThat(itens(l1)).hasSize(1);
	}
}
