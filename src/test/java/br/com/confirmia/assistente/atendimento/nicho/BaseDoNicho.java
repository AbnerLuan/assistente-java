package br.com.confirmia.assistente.atendimento.nicho;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.atendimento.BaseDaNuvem;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da fatia VE (modelo do nicho): o atendimento com o provedor nuvem (Anthropic falsa do loopback) e o relógio de teste. Cada subclasse liga a
 * chave com {@code @TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")}. Os modelos vêm de {@code nichos-completos} (a estética sem
 * marcador {@code [A ...]}), porque a aplicação do modelo real, com marcador, é recusada (modelo_incompleto).
 */
@org.springframework.test.context.TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
abstract class BaseDoNicho extends BaseDaNuvem {

	static final String ROTA_DO_MODELO = "/api/atendimento/numeros/%d/modelo";
	static final String ROTA_DA_LISTA = "/api/atendimento/nichos";

	@Autowired
	protected ModelosDeNicho modelos;

	protected MvcResult get(String url, String token) {
		var b = MockMvcRequestBuilders.get(url);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		return chamar(b);
	}

	protected MvcResult post(String url, String token, String corpo) {
		var b = MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		return chamar(b);
	}

	protected MvcResult aplicar(long numeroId, String corpo) {
		return post(ROTA_DO_MODELO.formatted(numeroId), tokenDoDono(), corpo);
	}

	protected JsonNode json(MvcResult r) {
		return corpo(r);
	}

	/** Um número "como novo": sem instruções, sem base, com a mensagem padrão, sem nicho e sem retomada. */
	protected void numeroComoNovo(long numeroId) {
		configs.garantirConfig(numeroId);
		jdbc.sql("UPDATE atendimento_config SET ia_instrucoes = NULL, ia_base = NULL, mensagem_transferencia = ?, nicho = NULL, nicho_versao = NULL, "
				+ "nicho_aplicado_em = NULL WHERE numero_id = ?")
				.params(br.com.confirmia.assistente.atendimento.ConfigDoAtendimento.MENSAGEM_TRANSFERENCIA_PADRAO,
						numeroId)
				.update();
		jdbc.sql("DELETE FROM retomada_config WHERE numero_id = ?").param(numeroId).update();
	}

	protected java.util.Map<String, Object> linhaDaConfig(long numeroId) {
		return jdbc.sql("SELECT ia_instrucoes, ia_base, mensagem_transferencia, nicho, nicho_versao FROM atendimento_config "
				+ "WHERE numero_id = ?").param(numeroId).query().singleRow();
	}
}
