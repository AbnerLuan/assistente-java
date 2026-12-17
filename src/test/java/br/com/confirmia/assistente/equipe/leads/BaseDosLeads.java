package br.com.confirmia.assistente.equipe.leads;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/**
 * Base dos testes dos leads do site (spec LD): o ATENDIMENTO com o dono da equipe, o carteiro falso e o e-mail da equipe configurado ({@link BaseDoCadastro}). Números e nomes inventados;
 * cada teste usa o IP de documentação {@code 203.0.113.x}.
 */
abstract class BaseDosLeads extends BaseDoCadastro {

	protected static final String ROTA = "/api/site/lead";
	protected static final String NUMERO = "42 90000-0001";
	protected static final String NORMALIZADO = "5542900000001";

	/** O corpo de um lead válido do site, mais os campos dados (em pares nome, valor; valor nulo tira o campo). */
	protected static String lead(Object... mudancas) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("nome", "Ana Teste");
		corpo.put("whatsapp", NUMERO);
		corpo.put("nicho", "estetica");
		corpo.put("volume", "20_50");
		corpo.put("pagina", "/estetica/");
		corpo.put("campanha", Map.of("utm_source", "instagram", "utm_campaign", "teste"));
		corpo.put("politica_versao", "4");
		corpo.put("site", "");
		for (int i = 0; i < mudancas.length; i += 2) {
			if (mudancas[i + 1] == null) {
				corpo.remove((String) mudancas[i]);
			}
			else {
				corpo.put((String) mudancas[i], mudancas[i + 1]);
			}
		}
		return JSON.writeValueAsString(corpo);
	}

	protected MvcResult enviarLead(String corpo) {
		return postDeIp(ROTA, corpo, "203.0.113.7");
	}

	protected List<Map<String, Object>> leads() {
		return linhasNaCamada("SELECT * FROM equipe.lead ORDER BY id");
	}

	/** Um comando como dono do schema na camada da equipe (o teste prepara o estado que a rota não alcança). */
	protected void semearComoDono(String sql) {
		naCamada(j -> j.sql(sql).update());
	}

	protected long totalDeLeads() {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.lead");
	}
}
