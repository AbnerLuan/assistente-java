package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * CA03.13 (D6): token fora do log, como main.py:35-57. Nenhuma linha de log da aplicação (nem as exceções) contém o
 * token do webhook ou um "Bearer valor"; o caminho aparece com [token]. Token sintético único por teste.
 */
@ExtendWith(OutputCaptureExtension.class)
class TokenForaDoLogTest extends BaseDoReceptor {

	private static final String SEGREDO_DO_WEBHOOK = "segredo-webhook-sintetico-dos-testes-0123456789";

	private static String tokenSintetico() {
		return "tok-" + UUID.randomUUID().toString().replace("-", "") + "_Z";
	}

	private static List<Logger> loggers() {
		return List.of(LoggerFactory.getLogger("assistente"),
				LoggerFactory.getLogger("br.com.confirmia.assistente.webhook.ProcessadorDoWebhook"),
				LoggerFactory.getLogger("org.springframework.web.servlet.DispatcherServlet"),
				LoggerFactory.getLogger("uvicorn.access"));
	}

	@Test
	void ca03_13_caminho_do_webhook_em_qualquer_log_sai_com_token_entre_colchetes(CapturedOutput saida) {
		// port: test_access_log_do_uvicorn_mascara_o_token
		String t = tokenSintetico();
		for (Logger log : loggers()) {
			log.warn("POST /webhook/evolution/teste/" + t + " HTTP/1.1 200");
			log.warn("POST {} HTTP/{} {}", "/webhook/evolution/teste/" + t + "?x=1", "1.1", 200);
			log.error("Falha em {}", "/webhook/evolution/te%20ste/" + t);
			log.warn("{} - \"POST /webhook/evolution/atend-b/{}\" 200", "1.2.3.4:5000", t);
		}
		String texto = saida.getAll();
		assertThat(texto).doesNotContain(t);
		assertThat(texto).contains("/webhook/evolution/teste/[token]");
		assertThat(texto).contains("/webhook/evolution/te%20ste/[token]");
		assertThat(texto).contains("/webhook/evolution/atend-b/[token]");
		assertThat(texto).contains("?x=1");
	}

	@Test
	void ca03_13_bearer_valor_vira_bearer_token(CapturedOutput saida) {
		String t = tokenSintetico();
		Logger log = LoggerFactory.getLogger("assistente");
		log.warn("Authorization: Bearer " + t + " recusado");
		log.warn("cabecalho {}", "bearer " + t + "x");
		log.warn("BEARER   " + t + ", fim");
		log.warn("Authorization: \"Bearer " + t + "\"");
		String texto = saida.getAll();
		assertThat(texto).doesNotContain(t);
		assertThat(texto).contains("Bearer [token]");
	}

	@Test
	void ca03_13_excecao_logada_com_token_na_mensagem_ou_na_causa_sai_mascarada(CapturedOutput saida) {
		String t = tokenSintetico();
		String b = tokenSintetico();
		var causa = new IllegalStateException("causa em /webhook/evolution/teste/" + t + " Bearer " + b);
		var erro = new RuntimeException("falha em /webhook/evolution/teste/" + t, causa);
		for (Logger log : loggers()) {
			log.error("explodiu", erro);
			log.error("explodiu com argumento {}", "x", erro);
		}
		String texto = saida.getAll();
		assertThat(texto).contains("explodiu").contains("falha em");
		assertThat(texto).doesNotContain(t).doesNotContain(b);
		assertThat(texto).contains("/webhook/evolution/teste/[token]");
	}

	@Test
	void ca03_13_outros_caminhos_e_textos_ficam_como_estao(CapturedOutput saida) {
		// port: test_access_log_nao_mexe_em_outros_caminhos
		LoggerFactory.getLogger("assistente").warn("1.2.3.4 - \"GET /api/numeros HTTP/1.1\" 200 sem bearer algum");
		LoggerFactory.getLogger("assistente").warn("rota /webhook/evolution/teste/ vazia");
		assertThat(saida.getAll()).contains("\"GET /api/numeros HTTP/1.1\" 200");
	}

	@Test
	void ca03_13_fluxo_real_do_receptor_nao_vaza_token_nem_bearer_nem_segredo(CapturedOutput saida) {
		// port: test_ca02_9_fluxo_completo_sem_segredo_no_log (o trecho do webhook)
		String errado = tokenSintetico();
		String bearer = tokenSintetico();
		String p = principal();
		String certo = token(p);
		semearConversa(numeroId, JID);
		// token errado (com cabeçalho Bearer), corpo quebrado, instance divergente, outro perfil e mensagem boa
		chamar(post("/webhook/evolution/" + p + "/" + errado, "{}".getBytes(), "application/json")
				.header("Authorization", "Bearer " + bearer));
		postar("/webhook/evolution/" + p + "/" + certo, "{".getBytes(), "application/json");
		var divergente = payload(JID, "LOG1", "oi");
		divergente.put("instance", "outra");
		postarMensagem(p, divergente);
		postarMensagem(doOutroPerfil(), payload(JID, "LOG2", "oi"));
		// exceção no processamento, com o caminho completo e um Bearer dentro da mensagem
		destino().explosao = new IllegalStateException("falha ao tratar /webhook/evolution/" + p + "/" + certo
				+ " com Authorization: Bearer " + bearer);
		postarMensagem(p, payload(JID, "LOG3", "oi"));
		assertThat(aguardar(() -> saida.getAll().contains("falha ao tratar"), 5000))
				.as("a exceção do processamento foi logada").isTrue();
		assentar();
		String texto = saida.getAll();
		assertThat(texto).doesNotContain(errado).doesNotContain(bearer).doesNotContain(certo);
		assertThat(texto).doesNotContain(token(doOutroPerfil()));
		assertThat(texto).doesNotContain(SEGREDO_DO_WEBHOOK);
		assertThat(texto).contains("/webhook/evolution/" + p + "/[token]");
	}
}
