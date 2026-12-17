package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * Spec LD, LD3: as rotas da equipe. CALD.11 (acesso e lista), CALD.12 (filtros), CALD.13 (PATCH), CALD.14 (abrir conversa), CALD.15 (cadastro à mão) e CALD.16 (apagar só o
 * dono e a auditoria sem nome nem número). Números e nomes inventados.
 */
class LeadsDaEquipeTest extends BaseDosLeads {

	private static final String LEADS = "/api/equipe/leads";

	private long semear(String nome, String numero, String nicho, String status, String volume, int minutosAtras) {
		String motivo = status.equals("perdido") ? "'sem_resposta'" : "NULL";
		return escalarNaCamada(Long.class,
				"INSERT INTO equipe.lead (nome, whatsapp, nicho, volume, pagina, campanha, status, motivo_perda, politica_versao, criado_em, atualizado_em) VALUES (?, ?, ?, ?, '/estetica/', "
						+ "'{\"fonte\": \"meta\"}'::jsonb, ?, " + motivo + ", '4', ?::timestamptz, ?::timestamptz) RETURNING id",
				nome, numero, nicho, volume, status, relogio.instant().minus(Duration.ofMinutes(minutosAtras)).toString(),
				relogio.instant().minus(Duration.ofMinutes(minutosAtras)).toString());
	}

	private JsonNode lista(String consulta) {
		var r = obter(LEADS + consulta, tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private List<String> nomes(String consulta) {
		var saida = new java.util.ArrayList<String>();
		lista(consulta).get("leads").forEach(l -> saida.add(l.get("nome").asString()));
		return saida;
	}

	private String tokenDoMembroComum() {
		long id = escalarNaCamada(Long.class, "INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
				+ "VALUES ('ju.ld', 'Juliana Souza', 'x', 'equipe', now(), now()) RETURNING id");
		long agora = relogio.instant().getEpochSecond();
		return assinar(CABECALHO, "{\"sub\":\"e:" + id + "\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	// --- CALD.11 ---

	@Test
	void cald11_sem_sessao_401_com_sessao_de_cliente_ou_de_acesso_403_e_a_equipe_le_a_lista_paginada_com_novos() {
		semear("Ana", "5542900000001", "estetica", "novo", "20_50", 30);
		semear("Bia", "5542900000002", "marcenaria", "novo", null, 10);
		semear("Cris", "5542900000003", "outro", "em_contato", "mais_50", 20);
		semear("Dani", "5542900000004", "estetica", "perdido", "ate_20", 5);

		for (String metodoEUrl : new String[]{"GET " + LEADS, "PATCH " + LEADS + "/1", "POST " + LEADS + "/1/abrir-conversa", "POST " + LEADS,
				"DELETE " + LEADS + "/1"}) {
			String[] partes = metodoEUrl.split(" ");
			assertThat(status(enviar(partes[0], partes[1], null, partes[0].equals("GET") || partes[0].equals("DELETE") ? null : "{}"))).as(metodoEUrl)
					.isEqualTo(401);
		}
		var cliente = criarCliente("Clínica Teste", "teste@clinica.example");
		liberarDaTrocaDeSenha(cliente);
		var acesso = enviar("POST", "/api/equipe/clientes/" + cliente.clienteId() + "/acesso", tokenDaEquipe(),
				json("modo", "ver", "motivo", "suporte do teste"));
		assertThat(status(acesso)).isEqualTo(201);
		for (String token : new String[]{tokenDoUsuarioNoCliente(cliente.usuarioId()), corpo(acesso).get("token").asString()}) {
			var negado = obter(LEADS, token);
			assertThat(status(negado)).isEqualTo(403);
			assertThat(detalhe(negado)).isEqualTo("master");
			assertThat(status(enviar("DELETE", LEADS + "/1", token, (String) null))).isEqualTo(403);
		}

		var corpo = lista("?status=novo,em_contato,perdido,virou_cliente");
		assertThat(corpo.get("novos").asInt()).isEqualTo(2);
		assertThat(corpo.get("total").asInt()).isEqualTo(4);
		assertThat(corpo.get("pagina").asInt()).isEqualTo(1);
		assertThat(corpo.get("por_pagina").asInt()).isEqualTo(50);
		assertThat(nomes("?status=novo,em_contato,perdido,virou_cliente")).as("a mais nova primeiro (por atualizado_em)").containsExactly("Dani", "Bia", "Cris",
				"Ana");
		var primeiro = corpo.get("leads").get(0);
		assertThat(primeiro.propertyNames()).contains("id", "nome", "whatsapp", "nicho", "volume", "pagina", "campanha", "status", "motivo_perda", "nota",
				"envios",
				"politica_versao", "criado_em", "atualizado_em", "primeiro_contato_em", "link_conversa");
		assertThat(primeiro.get("link_conversa").asString()).startsWith("https://wa.me/5542900000004?text=");
		assertThat(primeiro.get("campanha").get("fonte").asString()).isEqualTo("meta");
	}

	@Test
	void cald11_a_lista_pagina_de_50_em_50() {
		for (int i = 0; i < 53; i++) {
			semear("Lead " + i, "55429000" + String.format("%05d", i), "outro", "novo", null, i);
		}
		var p1 = lista("");
		assertThat(p1.get("leads")).hasSize(50);
		assertThat(p1.get("total").asInt()).isEqualTo(53);
		var p2 = lista("?pagina=2");
		assertThat(p2.get("leads")).hasSize(3);
		assertThat(p2.get("pagina").asInt()).isEqualTo(2);
		assertThat(p2.get("leads").get(0).get("nome").asString()).isEqualTo("Lead 50");
		assertThat(status(obter(LEADS + "?pagina=0", tokenDaEquipe()))).isEqualTo(422);
		assertThat(status(obter(LEADS + "?status=inexistente", tokenDaEquipe()))).isEqualTo(422);
		assertThat(status(obter(LEADS + "?nicho=x", tokenDaEquipe()))).isEqualTo(422);
		assertThat(status(obter(LEADS + "?dias=0", tokenDaEquipe()))).isEqualTo(422);
	}

	@Test
	void cald11_sem_filtro_a_lista_traz_todos_os_status() {
		semear("Ana", "5542900000001", "estetica", "virou_cliente", null, 30);
		semear("Bia", "5542900000002", "estetica", "novo", null, 20);
		assertThat(nomes("")).containsExactly("Bia", "Ana");
	}

	// --- CALD.12 ---

	@Test
	void cald12_busca_com_letras_so_olha_o_nome_e_so_busca_numero_com_4_digitos_ou_mais() {
		semear("Maria Souza", "5542999990001", "estetica", "novo", null, 10);
		semear("Maria Lima", "5521988882222", "estetica", "novo", null, 20);
		semear("Joana 2", "5511977773333", "estetica", "novo", null, 30);
		assertThat(nomes("?busca=Maria 2")).as("os dígitos não entram quando há letras").containsExactly("Maria Souza", "Maria Lima");
		assertThat(nomes("?busca=9999")).containsExactly("Maria Souza");
		assertThat(nomes("?busca=(42) 9999")).containsExactly("Maria Souza");
		assertThat(nomes("?busca=2")).as("menos de 4 dígitos busca só no nome").containsExactly("Joana 2");
	}

	@Test
	void cald12_filtros_por_status_nicho_dias_e_busca_devolvem_so_o_que_casa() {
		semear("Ana Souza", "5542900000001", "estetica", "novo", null, 60);
		semear("Bia Lima", "5542911112222", "marcenaria", "em_contato", null, 60 * 24 * 10);
		semear("Cris 50% _off", "5511988887777", "estetica", "perdido", null, 60 * 24 * 40);
		semear("Dani Souza", "5521977776666", "outro", "virou_cliente", null, 60 * 24 * 100);

		assertThat(nomes("?status=novo")).containsExactly("Ana Souza");
		assertThat(nomes("?status=novo,em_contato")).containsExactly("Ana Souza", "Bia Lima");
		assertThat(nomes("?nicho=estetica")).containsExactly("Ana Souza", "Cris 50% _off");
		assertThat(nomes("?dias=7")).containsExactly("Ana Souza");
		assertThat(nomes("?dias=30")).containsExactly("Ana Souza", "Bia Lima");
		assertThat(nomes("?dias=90")).containsExactly("Ana Souza", "Bia Lima", "Cris 50% _off");
		assertThat(nomes("")).hasSize(4);
		// a busca: pelo nome (sem diferenciar maiúscula), por pedaço do nome com coringa de SQL, e pelo número com ou sem máscara
		assertThat(nomes("?busca=souza")).containsExactly("Ana Souza", "Dani Souza");
		assertThat(nomes("?busca=50%")).containsExactly("Cris 50% _off");
		assertThat(nomes("?busca=%")).as("o % do usuário não é coringa").containsExactly("Cris 50% _off");
		assertThat(nomes("?busca=_")).containsExactly("Cris 50% _off");
		assertThat(nomes("?busca=(42) 91111-2222")).containsExactly("Bia Lima");
		assertThat(nomes("?busca=5542900000001")).containsExactly("Ana Souza");
		assertThat(nomes("?busca=988887777")).containsExactly("Cris 50% _off");
		// filtros somados
		assertThat(nomes("?status=novo,perdido&nicho=estetica&dias=7")).containsExactly("Ana Souza");
		// os novos do menu não dependem do filtro
		assertThat(lista("?status=perdido").get("novos").asInt()).isEqualTo(1);
	}

	// --- CALD.13 ---

	@Test
	void cald13_perdido_sem_motivo_da_422_e_a_primeira_saida_de_novo_grava_o_primeiro_contato() {
		long id = semear("Ana", "5542900000001", "estetica", "novo", null, 60);
		var sem = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "perdido"));
		assertThat(status(sem)).isEqualTo(422);
		assertThat(corpo(sem).get("detail").get(0).get("loc").toString()).contains("motivo_perda");
		assertThat(escalarNaCamada(String.class, "SELECT status FROM equipe.lead")).isEqualTo("novo");
		assertThat(status(enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "perdido", "motivo_perda", "talvez")))).isEqualTo(422);
		assertThat(status(enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "ativo")))).isEqualTo(422);
		assertThat(status(enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("nota", "x".repeat(501))))).isEqualTo(422);
		assertThat(status(enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("nome", "Outro")))).as("só status, motivo e nota").isEqualTo(422);

		var primeiro = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "em_contato"));
		assertThat(status(primeiro)).as(texto(primeiro)).isEqualTo(200);
		assertThat(corpo(primeiro).get("status").asString()).isEqualTo("em_contato");
		String contato = escalarNaCamada(String.class, "SELECT primeiro_contato_em::text FROM equipe.lead");
		assertThat(contato).isNotNull();
		assertThat(escalarNaCamada(Long.class, "SELECT atualizado_por FROM equipe.lead")).isEqualTo(1L);

		relogio.avancar(Duration.ofHours(2));
		var perdido = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "perdido", "motivo_perda", "preco", "nota", "  achou caro  "));
		assertThat(status(perdido)).as(texto(perdido)).isEqualTo(200);
		assertThat(corpo(perdido).get("motivo_perda").asString()).isEqualTo("preco");
		assertThat(corpo(perdido).get("nota").asString()).isEqualTo("achou caro");
		assertThat(escalarNaCamada(String.class, "SELECT primeiro_contato_em::text FROM equipe.lead")).as("as seguintes não mudam").isEqualTo(contato);
		// voltar a novo e sair de novo também não muda; sair de perdido limpa o motivo; só a nota mantém o status
		enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "novo"));
		assertThat(escalarNaCamada(Boolean.class, "SELECT motivo_perda IS NULL FROM equipe.lead")).isTrue();
		enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("status", "virou_cliente"));
		assertThat(escalarNaCamada(String.class, "SELECT primeiro_contato_em::text FROM equipe.lead")).isEqualTo(contato);
		var nota = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("nota", null));
		assertThat(status(nota)).isEqualTo(200);
		assertThat(escalarNaCamada(Boolean.class, "SELECT nota IS NULL FROM equipe.lead")).isTrue();
		assertThat(escalarNaCamada(String.class, "SELECT status FROM equipe.lead")).isEqualTo("virou_cliente");
		// um lead que não existe
		assertThat(status(enviar("PATCH", LEADS + "/9999", tokenDaEquipe(), json("status", "em_contato")))).isEqualTo(404);
	}

	@Test
	void cald13_perdido_ja_com_motivo_aceita_mudar_so_a_nota_e_o_atualizado_em_anda() {
		long id = semear("Ana", "5542900000001", "estetica", "perdido", null, 60);
		String antes = escalarNaCamada(String.class, "SELECT atualizado_em::text FROM equipe.lead");
		var r = enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("nota", "ligar em janeiro"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT atualizado_em::text FROM equipe.lead")).isNotEqualTo(antes);
		assertThat(escalarNaCamada(String.class, "SELECT status || '/' || motivo_perda FROM equipe.lead")).isEqualTo("perdido/sem_resposta");
	}

	// --- CALD.14 ---

	@Test
	void cald14_abrir_conversa_devolve_o_link_com_a_mensagem_e_muda_novo_para_em_contato() {
		long id = semear("Ana Souza", "5542900000001", "estetica", "novo", null, 60);
		var r = enviar("POST", LEADS + "/" + id + "/abrir-conversa", tokenDoMembroComum(), (String) null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String link = corpo(r).get("link_conversa").asString();
		assertThat(link).startsWith("https://wa.me/5542900000001?text=");
		String texto = URLDecoder.decode(link.substring(link.indexOf("?text=") + 6), StandardCharsets.UTF_8);
		assertThat(texto).isEqualTo(
				"Oi, Ana Souza! Aqui é Juliana, da Deu Retorno. Vi que você deixou seu contato no site. Posso te contar em 2 minutos como funciona?");
		assertThat(corpo(r).get("status").asString()).isEqualTo("em_contato");
		assertThat(escalarNaCamada(String.class, "SELECT status FROM equipe.lead")).isEqualTo("em_contato");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.lead WHERE primeiro_contato_em IS NOT NULL")).isEqualTo(1L);
		// o link da lista é o mesmo da rota
		var item = lista("").get("leads").get(0);
		assertThat(item.get("link_conversa").asString()).isEqualTo(link.replace("Juliana", "Administrador"));
	}

	@Test
	void cald14_em_perdido_ou_em_contato_o_status_nao_muda_e_o_link_sai_igual() {
		long perdido = semear("Ana", "5542900000001", "estetica", "perdido", null, 60);
		long contato = semear("Bia", "5542900000002", "estetica", "em_contato", null, 60);
		var r = enviar("POST", LEADS + "/" + perdido + "/abrir-conversa", tokenDaEquipe(), (String) null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("perdido");
		assertThat(corpo(r).get("link_conversa").asString()).startsWith("https://wa.me/5542900000001?text=");
		assertThat(status(enviar("POST", LEADS + "/" + contato + "/abrir-conversa", tokenDaEquipe(), (String) null))).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT string_agg(status, ',' ORDER BY id) FROM equipe.lead")).isEqualTo("perdido,em_contato");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.lead WHERE primeiro_contato_em IS NOT NULL"))
				.as("nada de primeiro contato fora do 'novo'").isZero();
		assertThat(status(enviar("POST", LEADS + "/9999/abrir-conversa", tokenDaEquipe(), (String) null))).isEqualTo(404);
	}

	// --- CALD.15 ---

	@Test
	void cald15_cadastro_a_mao_grava_com_pagina_manual_e_passa_pelas_mesmas_regras() {
		var r = enviar("POST", LEADS, tokenDaEquipe(), json("nome", "Bia Teste", "whatsapp", "(42) 90000-0009", "nicho", "imobiliaria", "volume", "ate_20"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("whatsapp").asString()).isEqualTo("5542900000009");
		assertThat(corpo(r).get("pagina").asString()).isEqualTo("manual");
		var linha = leads().getFirst();
		assertThat(linha).containsEntry("pagina", "manual").containsEntry("status", "novo").containsEntry("envios", 1).containsEntry("volume", "ate_20")
				.containsEntry("atualizado_por", 1L);
		assertThat(carteiro.enviados()).as("o lead à mão não manda aviso").isEmpty();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo LIKE 'lead%'")).as("e não gasta o limite do site").isZero();

		for (String ruim : new String[]{"(20) 99999-9999", "123"}) {
			var e = enviar("POST", LEADS, tokenDaEquipe(), json("nome", "Bia Teste", "whatsapp", ruim, "nicho", "outro"));
			assertThat(status(e)).isEqualTo(422);
			assertThat(corpo(e).get("detail").get(0).get("loc").toString()).contains("whatsapp");
		}
		for (String nome : new String[]{"", "A", "x".repeat(61), "http://x.com"}) {
			assertThat(status(enviar("POST", LEADS, tokenDaEquipe(), json("nome", nome, "whatsapp", NUMERO, "nicho", "outro")))).as(nome).isEqualTo(422);
		}
		assertThat(status(enviar("POST", LEADS, tokenDaEquipe(), json("nome", "Bia", "whatsapp", NUMERO, "nicho", "dentista")))).isEqualTo(422);
		assertThat(totalDeLeads()).isEqualTo(1);
	}

	// --- CALD.16 ---

	@Test
	void cald16_so_o_dono_apaga_e_a_auditoria_nao_guarda_nome_nem_numero() {
		long id = semear("Zelda Sintetica", "5542900000007", "estetica", "novo", null, 60);
		var negado = enviar("DELETE", LEADS + "/" + id, tokenDoMembroComum(), (String) null);
		assertThat(status(negado)).isEqualTo(403);
		assertThat(detalhe(negado)).isEqualTo("administrador");
		assertThat(totalDeLeads()).isEqualTo(1);

		var feito = enviar("DELETE", LEADS + "/" + id, tokenDaEquipe(), (String) null);
		assertThat(status(feito)).as(texto(feito)).isEqualTo(204);
		assertThat(totalDeLeads()).isZero();
		var auditoria = escalarNoCliente(1L, String.class,
				"SELECT string_agg(metodo || ' ' || rota || ' ' || coalesce(alvo::text, '') || ' ' || status, E'\\n') FROM painel_auditoria WHERE metodo = 'DELETE'");
		assertThat(auditoria).contains("DELETE /api/equipe/leads/{id}").contains("\"id\": " + id).contains("204").doesNotContain("Zelda")
				.doesNotContain("900000");
		assertThat(escalarNoCliente(1L, String.class, "SELECT string_agg(painel_auditoria::text, E'\\n') FROM painel_auditoria")).doesNotContain("Zelda")
				.doesNotContain("5542900000007");
		// apagar de novo: 404
		assertThat(status(enviar("DELETE", LEADS + "/" + id, tokenDaEquipe(), (String) null))).isEqualTo(404);
	}

	@Test
	void as_escritas_da_equipe_ficam_na_auditoria_sem_corpo() {
		long id = semear("Ana Sintetica", "5542900000001", "estetica", "novo", null, 60);
		enviar("PATCH", LEADS + "/" + id, tokenDaEquipe(), json("nota", "numero 42900000001"));
		MvcResult r = enviar("POST", LEADS + "/" + id + "/abrir-conversa", tokenDaEquipe(), (String) null);
		assertThat(status(r)).isEqualTo(200);
		var todas = escalarNoCliente(1L, String.class, "SELECT string_agg(painel_auditoria::text, E'\\n') FROM painel_auditoria");
		assertThat(todas).contains("PATCH").contains("abrir-conversa").doesNotContain("42900000001").doesNotContain("Ana Sintetica");
	}
}
