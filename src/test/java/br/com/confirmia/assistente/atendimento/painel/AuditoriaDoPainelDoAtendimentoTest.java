package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * CA14.21 (D11): cada escrita (POST, PUT, DELETE) grava uma linha em painel_auditoria com o status real (inclusive 4xx e 5xx), a
 * rota-modelo e o alvo SO com os ids do caminho no formato do json.dumps padrao (", " e ": "), nunca o jid; leituras (e a imagem) nao
 * gravam. Portado de test_ca13_9_alvo_so_com_ids_numericos (painel/test_spec13_usuarios.py).
 */
class AuditoriaDoPainelDoAtendimentoTest extends BaseDoPainelDoAtendimento {

	long conv;

	@BeforeEach
	void semear() {
		conv = conversaDoAtendimento(numA, CLI, "ia", "Ana");
	}

	private Map<String, Object> ultima() {
		return ultimaAuditoria();
	}

	@Test
	void ca14_21_estado_alvo_conversa_id_com_200_422_e_404() {
		estadoPelo(conv, "humano");
		assertThat(ultima().get("alvo")).isEqualTo("{\"conversa_id\": " + conv + "}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(200);
		assertThat(ultima().get("metodo")).isEqualTo("POST");
		assertThat(ultima().get("rota")).isEqualTo("/api/atendimento/conversas/{conversa_id}/estado");
		assertThat(ultima().get("login")).isEqualTo("master");
		post("/conversas/" + conv + "/estado", "{\"estado\":\"x\"}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(422);
		assertThat(ultima().get("alvo")).isEqualTo("{\"conversa_id\": " + conv + "}");
		estadoPelo(9999, "ia");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(404);
		assertThat(ultima().get("alvo")).isEqualTo("{\"conversa_id\": 9999}");
	}

	@Test
	void ca14_21_mensagens_grava_201_200_202_409_429_e_502_com_o_status_real() {
		enviarMensagem(conv, CH1, "oi");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(201);
		assertThat(ultima().get("rota")).isEqualTo("/api/atendimento/conversas/{conversa_id}/mensagens");
		enviarMensagem(conv, CH1, "oi");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(200);
		reservar(CH2, conv, numA, sha256("x"), "incerto", agoraMais(-5));
		enviarMensagem(conv, CH2, "x");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(202);
		enviarMensagem(conv, CH1, "outro texto");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(409);
		evo.falhar("sendtext", "400");
		enviarMensagem(conv, CH3, "falha");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(502);
		for (int i = 0; i < 20; i++) {
			reservar("00000000-0000-4000-8000-0000000000%02d".formatted(i), conv, numA, "s" + i, "enviado", agoraMais(-1));
		}
		enviarMensagem(conv, "44444444-4444-4444-8444-444444444444", "z");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(429);
		assertThat(ultima().get("alvo")).isEqualTo("{\"conversa_id\": " + conv + "}");
	}

	@Test
	void ca14_21_put_config_grava_200_422_409_e_502_com_alvo_numero_id() {
		put("/numeros/" + numA + "/config", "{\"agrupamento_s\":9}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(200);
		assertThat(ultima().get("alvo")).isEqualTo("{\"numero_id\": " + numA + "}");
		assertThat(ultima().get("rota")).isEqualTo("/api/atendimento/numeros/{numero_id}/config");
		put("/numeros/" + numA + "/config", "{\"agrupamento_s\":1}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(422);
		config(numB, "papel", "comandos");
		put("/numeros/" + numA + "/config", "{\"papel\":\"comandos\"}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(409);
		evo.falhar("grupos", "500");
		put("/numeros/" + numA + "/config", "{\"grupo_interno_jid\":\"" + GRUPO_A + "\"}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(502);
	}

	@Test
	void ca14_21_bloqueios_e_contatos_gravam_o_numero_id_sem_o_jid() {
		post("/numeros/" + numA + "/bloqueios", "{\"jid\":\"" + CLI + "\"}");
		assertThat(ultima().get("alvo")).isEqualTo("{\"numero_id\": " + numA + "}");
		assertThat(((Number) ultima().get("status")).intValue()).isEqualTo(201);
		delete("/numeros/" + numA + "/bloqueios/" + CLI_TEL);
		assertThat(ultima().get("alvo")).isEqualTo("{\"numero_id\": " + numA + "}");
		assertThat(ultima().get("rota")).isEqualTo("/api/atendimento/numeros/{numero_id}/bloqueios/{jid}");
		delete("/contatos/" + numA + "/" + CLI_TEL);
		assertThat(ultima().get("alvo")).isEqualTo("{\"numero_id\": " + numA + "}");
		assertThat(ultima().get("rota")).isEqualTo("/api/atendimento/contatos/{numero_id}/{jid}");
		for (var l : auditoriaDoAtendimento()) {
			assertThat(String.valueOf(l.get("alvo"))).doesNotContain(CLI_TEL);
		}
	}

	@Test
	void ca14_21_leituras_e_a_imagem_nao_gravam() {
		long m = mensagem(conv, "user", "[imagem] f", "2026-10-12T09:00:00", "WA1");
		evo.midia(JPEG);
		evo.corpoDosGrupos("[]");
		for (String rota : new String[] { "/conversas", "/conversas/" + conv, "/conversas/" + conv + "/mensagens",
				"/conversas/" + conv + "/mensagens/" + m + "/imagem", "/numeros/" + numA + "/config", "/comandos", "/modos",
				"/numeros/resumo", "/numeros/" + numA + "/custos", "/numeros/" + numA + "/grupos", "/aguardando",
				"/numeros/" + numA + "/bloqueios" }) {
			assertThat(get(rota).status()).as(rota).isEqualTo(200);
		}
		assertThat(auditoriaDoAtendimento()).isEmpty();
	}

	@Test
	void ca14_21_o_422_do_pydantic_antes_da_permissao_ganha_linha_pelo_token() {
		long u = criarUsuario("sem-permissao", Map.of("logs", "ver"));
		// JSON malformado: o 422 sai antes das dependencias (o FastAPI le o corpo antes do token e da permissao); o literal errado
		// de um JSON valido so aparece depois da permissao (403)
		var r = http("POST", API + "/conversas/" + conv + "/estado", tokenDoUsuario(u), "{\"estado\":");
		assertThat(r.status()).isEqualTo(422);
		var l = ultima();
		assertThat(l).isNotNull();
		assertThat(((Number) l.get("usuario_id")).longValue()).isEqualTo(u);
		assertThat(l.get("login")).isEqualTo("sem-permissao");
		assertThat(((Number) l.get("status")).intValue()).isEqualTo(422);
	}

	@Test
	void ca14_21_o_401_nao_grava() {
		http("POST", API + "/conversas/" + conv + "/estado", null, "{\"estado\":\"ia\"}");
		http("DELETE", API + "/contatos/" + numA + "/" + CLI_TEL, "lixo", (String) null);
		assertThat(auditoriaDoAtendimento()).isEmpty();
	}

	@Test
	void ca14_21_a_linha_do_usuario_leva_usuario_id_e_login() {
		long u = criarUsuario("ana", Map.of("atendimento_conversas", "editar"));
		http("POST", API + "/conversas/" + conv + "/estado", tokenDoUsuario(u), "{\"estado\":\"humano\"}");
		assertThat(((Number) ultima().get("usuario_id")).longValue()).isEqualTo(u);
		assertThat(ultima().get("login")).isEqualTo("ana");
	}
}
