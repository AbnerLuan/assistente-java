package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Spec LD, LD2: a rota pública do formulário do site. CALD.1 (grava), CALD.2 (normalização e 422 pela rota), CALD.3 (nome, nicho e volume), CALD.4 (isca), CALD.5 (D9: o mesmo número),
 * CALD.7 (corpo acima de 4 KB), CALD.8 (nada de dado no log) e CALD.10 (e-mail à equipe sem o número).
 */
@ExtendWith(OutputCaptureExtension.class)
class LeadsDoSiteTest extends BaseDosLeads {

	@Test
	void cald1_corpo_valido_grava_um_lead_novo_com_a_campanha_so_com_as_chaves_permitidas_e_responde_202() {
		var r = enviarLead(lead("campanha", Map.of("utm_source", "instagram", "utm_campaign", "teste", "fbclid", "ABC123", "gclid", "XYZ", "qualquer", "x")));
		assertThat(status(r)).as(texto(r)).isEqualTo(202);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(corpo(r).propertyNames()).containsExactly("ok");

		var linha = leads().getFirst();
		assertThat(linha).containsEntry("nome", "Ana Teste").containsEntry("whatsapp", NORMALIZADO).containsEntry("nicho", "estetica")
				.containsEntry("volume", "20_50").containsEntry("pagina", "/estetica/").containsEntry("status", "novo").containsEntry("envios", 1)
				.containsEntry("politica_versao", "4").containsEntry("primeiro_contato_em", null).containsEntry("atualizado_por", null)
				.containsEntry("motivo_perda", null).containsEntry("nota", null);
		// fbclid/gclid não são guardados: só viram a fonte (fonte não veio, então meta; o gclid só vale sem fbclid)
		assertThat(linha.get("campanha").toString()).contains("\"utm_source\"").contains("instagram").contains("\"utm_campaign\"").doesNotContain("fbclid")
				.doesNotContain("gclid").doesNotContain("qualquer").doesNotContain("ABC123");
		assertThat(escalarNaCamada(String.class, "SELECT campanha ->> 'fonte' FROM equipe.lead")).isEqualTo("meta");
		assertThat(escalarNaCamada(Long.class,
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'lead' AND column_name IN ('ip', 'agente')"))
				.as("nenhum IP no lead").isZero();
	}

	@Test
	void cald1_o_gclid_sozinho_vira_a_fonte_google_e_a_fonte_informada_vale() {
		enviarLead(lead("campanha", Map.of("gclid", "XYZ")));
		assertThat(escalarNaCamada(String.class, "SELECT campanha ->> 'fonte' FROM equipe.lead")).isEqualTo("google");
		enviarLead(lead("whatsapp", "42 90000-0002", "campanha", Map.of("fonte", "indicacao", "fbclid", "ABC")));
		assertThat(escalarNaCamada(String.class, "SELECT campanha ->> 'fonte' FROM equipe.lead WHERE whatsapp = '5542900000002'")).isEqualTo("indicacao");
	}

	@Test
	void cald1_a_campanha_e_opcional_e_valor_grande_e_cortado_em_100() {
		assertThat(status(enviarLead(lead("campanha", null, "volume", null)))).isEqualTo(202);
		assertThat(escalarNaCamada(String.class, "SELECT campanha::text FROM equipe.lead")).isEqualTo("{}");
		assertThat(escalarNaCamada(Boolean.class, "SELECT volume IS NULL FROM equipe.lead")).isTrue();
		enviarLead(lead("whatsapp", "42 90000-0002", "campanha", Map.of("utm_term", "x".repeat(300))));
		assertThat(escalarNaCamada(Long.class, "SELECT length(campanha ->> 'utm_term') FROM equipe.lead WHERE whatsapp = '5542900000002'")).isEqualTo(100L);
	}

	@Test
	void cald2_as_formas_do_whatsapp_gravam_o_mesmo_numero() {
		for (String forma : new String[]{"(42) 99999-9999", "42999999999", "+55 42 99999-9999", "5542999999999"}) {
			assertThat(status(enviarLead(lead("whatsapp", forma)))).isEqualTo(202);
			// um dia depois: nem o limite por número nem o do IP atrapalham
			relogio.avancar(Duration.ofHours(25));
		}
		assertThat(totalDeLeads()).as("é o mesmo número: um lead só (D9)").isEqualTo(1);
		assertThat(leads().getFirst()).containsEntry("whatsapp", "5542999999999").containsEntry("envios", 4);
	}

	@Test
	void cald2_ddd_inexistente_e_tamanho_fora_da_faixa_dao_422_com_loc_no_whatsapp() {
		for (String ruim : new String[]{"(20) 99999-9999", "42 9999", "55 42 99999-99999", "123"}) {
			var r = enviarLead(lead("whatsapp", ruim));
			assertThat(status(r)).as(ruim).isEqualTo(422);
			var erro = corpo(r).get("detail").get(0);
			assertThat(erro.get("loc").toString()).contains("body").contains("whatsapp");
			assertThat(erro.get("msg").asString()).isNotBlank();
		}
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void cald3_nome_vazio_curto_longo_ou_com_link_da_422_e_nicho_fora_da_lista_tambem() {
		for (String nome : new String[]{"", " ", "A", " A ", "x".repeat(61), "veja http://x.com", "www.site.com", "<b>oi</b>", "Visite HTTPS://x"}) {
			var r = enviarLead(lead("nome", nome));
			assertThat(status(r)).as("nome '" + nome + "'").isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").toString()).contains("nome");
		}
		assertThat(status(enviarLead(lead("nicho", "dentista")))).isEqualTo(422);
		assertThat(status(enviarLead(lead("nicho", null)))).isEqualTo(422);
		assertThat(status(enviarLead(lead("volume", "muito")))).isEqualTo(422);
		assertThat(status(enviarLead(lead("politica_versao", null)))).isEqualTo(422);
		assertThat(status(enviarLead(lead("pagina", "x".repeat(101))))).isEqualTo(422);
		assertThat(totalDeLeads()).isZero();
		// o nome é aparado e aceita acento e o limite de 60
		assertThat(status(enviarLead(lead("nome", "  " + "á".repeat(60) + "  ")))).isEqualTo(202);
		assertThat(leads().getFirst().get("nome")).isEqualTo("á".repeat(60));
	}

	@Test
	void cald3_volume_ausente_ou_nulo_grava_null() {
		assertThat(status(enviarLead(lead("volume", null)))).isEqualTo(202);
		assertThat(leads().getFirst().get("volume")).isNull();
	}

	@Test
	void cald4_isca_preenchida_responde_202_e_nao_grava_nada() {
		var r = enviarLead(lead("site", "http://spam.example"));
		assertThat(status(r)).isEqualTo(202);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(totalDeLeads()).isZero();
		assertThat(carteiro.enviados()).isEmpty();
		// a isca vale mesmo com o resto inválido, e não gasta limite
		assertThat(status(enviarLead(lead("site", "x", "nome", "")))).isEqualTo(202);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo LIKE 'lead%'")).isZero();
	}

	@Test
	void cald5_o_mesmo_numero_em_menos_de_24h_atualiza_o_mesmo_lead() {
		enviarLead(lead());
		var primeiro = leads().getFirst();
		relogio.avancar(Duration.ofHours(3));
		var r = postDeIp(ROTA, lead("nome", "Ana Nova", "nicho", "outro", "volume", "mais_50", "whatsapp", "(42) 9 0000-0001"), "203.0.113.8");
		assertThat(status(r)).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(1);
		var depois = leads().getFirst();
		assertThat(depois).containsEntry("id", primeiro.get("id")).containsEntry("envios", 2).containsEntry("nome", "Ana Nova").containsEntry("nicho", "outro")
				.containsEntry("volume", "mais_50").containsEntry("criado_em", primeiro.get("criado_em"));
		assertThat(depois.get("atualizado_em")).isNotEqualTo(primeiro.get("atualizado_em"));
		assertThat(escalarNaCamada(Boolean.class, "SELECT atualizado_em > criado_em FROM equipe.lead")).isTrue();
	}

	@Test
	void cald5_depois_de_24h_com_o_anterior_perdido_ou_virou_cliente_cria_um_novo_e_com_novo_ou_em_contato_atualiza_o_mesmo() {
		enviarLead(lead());
		relogio.avancar(Duration.ofHours(25));
		// o anterior ainda está 'novo': atualiza o mesmo
		postDeIp(ROTA, lead(), "203.0.113.8");
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(leads().getFirst()).containsEntry("envios", 2);

		semearComoDono("UPDATE equipe.lead SET status = 'em_contato'");
		relogio.avancar(Duration.ofHours(25));
		postDeIp(ROTA, lead(), "203.0.113.9");
		assertThat(totalDeLeads()).as("em_contato atualiza o mesmo").isEqualTo(1);

		semearComoDono("UPDATE equipe.lead SET status = 'perdido', motivo_perda = 'sem_resposta'");
		relogio.avancar(Duration.ofHours(25));
		postDeIp(ROTA, lead(), "203.0.113.10");
		assertThat(totalDeLeads()).as("perdido, 24 h depois: lead novo").isEqualTo(2);
		assertThat(leads().get(1)).containsEntry("status", "novo").containsEntry("envios", 1);

		semearComoDono("UPDATE equipe.lead SET status = 'virou_cliente' WHERE id = 2");
		relogio.avancar(Duration.ofHours(25));
		postDeIp(ROTA, lead(), "203.0.113.11");
		assertThat(totalDeLeads()).as("virou_cliente, 24 h depois: lead novo").isEqualTo(3);
	}

	@Test
	void cald5_perdido_dentro_das_24h_continua_sendo_o_mesmo_lead() {
		enviarLead(lead());
		semearComoDono("UPDATE equipe.lead SET status = 'perdido', motivo_perda = 'sem_resposta'");
		relogio.avancar(Duration.ofHours(2));
		postDeIp(ROTA, lead(), "203.0.113.8");
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(leads().getFirst()).containsEntry("envios", 2).containsEntry("status", "perdido");
	}

	@Test
	void cald5_a_janela_de_24h_conta_do_ultimo_envio_e_nao_da_atualizacao_da_equipe() {
		enviarLead(lead());
		relogio.avancar(Duration.ofHours(47));
		long id = leads().getFirst().get("id") instanceof Number num ? num.longValue() : 0;
		// a equipe perde o lead pela rota (dia 3, 9h): isso renova atualizado_em, não o último envio
		assertThat(status(enviar("PATCH", "/api/equipe/leads/" + id, tokenDaEquipe(), "{\"status\":\"perdido\",\"motivo_perda\":\"sem_resposta\"}")))
				.isEqualTo(200);
		relogio.avancar(Duration.ofHours(6));
		carteiro.zerar();
		postDeIp(ROTA, lead(), "203.0.113.8");
		assertThat(totalDeLeads()).as("mais de 24 h do último envio, perdido: lead novo").isEqualTo(2);
		assertThat(leads().get(1)).containsEntry("status", "novo").containsEntry("envios", 1);
		assertThat(carteiro.enviados()).as("e-mail do lead novo").hasSize(1);
	}

	@Test
	void cald5_reenvio_dentro_de_24h_do_ultimo_envio_atualiza_mesmo_se_a_equipe_ja_perdeu_o_lead() {
		enviarLead(lead());
		long id = leads().getFirst().get("id") instanceof Number num ? num.longValue() : 0;
		relogio.avancar(Duration.ofHours(1));
		assertThat(status(enviar("PATCH", "/api/equipe/leads/" + id, tokenDaEquipe(), "{\"status\":\"perdido\",\"motivo_perda\":\"sem_resposta\"}")))
				.isEqualTo(200);
		relogio.avancar(Duration.ofHours(20));
		postDeIp(ROTA, lead(), "203.0.113.8");
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(leads().getFirst()).containsEntry("envios", 2).containsEntry("status", "perdido");
	}

	@Test
	void cald7_corpo_acima_de_4_kb_e_recusado_com_413_sem_gravar() {
		var grande = lead("campanha", Map.of("utm_content", "y".repeat(5000)));
		assertThat(grande.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isGreaterThan(4096);
		var r = enviarLead(grande);
		assertThat(status(r)).isEqualTo(413);
		assertThat(totalDeLeads()).isZero();
		// e logo abaixo do teto passa
		assertThat(status(enviarLead(lead("campanha", Map.of("utm_content", "y".repeat(100)))))).isEqualTo(202);
	}

	@Test
	void cald8_nenhum_nome_numero_ou_ip_aparece_no_log(CapturedOutput saida) {
		postDeIp(ROTA, lead("nome", "Zelda Sintetica"), "203.0.113.77");
		postDeIp(ROTA, lead("nome", "Zelda Sintetica"), "203.0.113.77");
		enviarLead(lead("whatsapp", "(20) 12345-6789", "nome", "Yara Sintetica"));
		postDeIp(ROTA, lead("nome", "Xena Sintetica", "whatsapp", "42 90000-0003", "site", "robo"), "203.0.113.78");
		String log = saida.getAll();
		assertThat(log).contains("lead gravado id=1").contains("lead atualizado id=1");
		assertThat(log).doesNotContain("Zelda").doesNotContain("Yara").doesNotContain("Xena").doesNotContain("900000").doesNotContain("90000-0")
				.doesNotContain("203.0.113.77").doesNotContain("203.0.113.78").doesNotContain("5542900000001");
	}

	@Test
	void cald10_lead_novo_manda_email_a_equipe_sem_o_numero_e_so_na_criacao() {
		enviarLead(lead("nome", "Ana Teste", "nicho", "marcenaria", "volume", "mais_50"));
		assertThat(carteiro.enviados()).hasSize(1);
		var email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("equipe@exemplo.test");
		assertThat(email.assunto()).contains("lead");
		for (String texto : new String[]{email.html(), email.texto(), email.assunto()}) {
			assertThat(texto).doesNotContain("900000").doesNotContain("90000-0").doesNotContain("5542").doesNotContain("203.0.113");
		}
		assertThat(email.html()).contains("Ana Teste").contains("Marcenaria").contains("/admin/equipe/leads");
		// o mesmo número de novo atualiza e não manda outro aviso
		enviarLead(lead());
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void cald10_sem_carteiro_ou_com_o_carteiro_falhando_o_lead_e_gravado_e_a_resposta_e_202() {
		carteiro.desligar();
		assertThat(status(enviarLead(lead()))).isEqualTo(202);
		carteiro.zerar();
		carteiro.falhar();
		assertThat(status(postDeIp(ROTA, lead("whatsapp", "42 90000-0002"), "203.0.113.8"))).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(2);
		assertThat(carteiro.enviados()).isEmpty();
	}

	@Test
	void a_rota_nao_exige_sessao_nem_guarda_ip_e_o_corpo_precisa_ser_json_de_objeto() {
		assertThat(status(enviarLead("[]"))).isEqualTo(422);
		assertThat(status(enviarLead("{\"nome\": \"x\", \"extra\": 1}"))).isEqualTo(422);
		assertThat(status(enviarLead(lead("extra", "campo que não existe")))).isEqualTo(422);
		assertThat(totalDeLeads()).isZero();
	}
}
