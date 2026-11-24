package br.com.confirmia.assistente.atendimento.assistente;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ClienteDoEndpoint;
import br.com.confirmia.assistente.atendimento.ClienteDoGateway;
import br.com.confirmia.assistente.base.config.AmbienteDoProcesso;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.nucleo.MascaraDoRegistro;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;

/**
 * A máscara e o envelope dos dados da assistente (at.py:128-193, spec 17 D7). Tudo o que vai ao modelo, ao banco e à resposta passa
 * por aqui. A ordem do Python: os tokens de webhook de todos os números lidos agora, a máscara geral do registro (valores do ambiente
 * e padrões Authorization, apikey e Bearer), a do gateway e a do endpoint. Os valores de segredo vêm do ambiente cru do processo.
 */
@Component
@NoPerfilAtendimento
public class MascaraDaAssistente {

	public static final String MARCA_CORTE = "… (cortado)";
	public static final int MAX_SAIDA_FERRAMENTA = 60_000;
	static final String TAG_DADOS = "dados_nao_confiaveis";
	private static final String MASCARA = "***";

	private final JdbcClient jdbc;
	private final AmbienteDoProcesso ambiente;
	private final WebhookDosNumeros webhooks;
	private final Monotonico monotonico;
	private final ClienteDoGateway gateway;
	private final ClienteDoEndpoint endpoint;

	MascaraDaAssistente(JdbcClient jdbc, AmbienteDoProcesso ambiente, WebhookDosNumeros webhooks, Monotonico monotonico,
			ClienteDoGateway gateway, ClienteDoEndpoint endpoint) {
		this.jdbc = jdbc;
		this.ambiente = ambiente;
		this.webhooks = webhooks;
		this.monotonico = monotonico;
		this.gateway = gateway;
		this.endpoint = endpoint;
	}

	private MascaraDoRegistro doRegistro() {
		return new MascaraDoRegistro(ambiente.variaveis(), webhooks::token, monotonico);
	}

	/** A máscara geral, depois a do gateway e a do endpoint. */
	public String limpar(String texto) {
		return endpoint.semSegredo(gateway.semSegredo(doRegistro().mascarar(semTokensAtuais(texto))));
	}

	/**
	 * Mascara os tokens de webhook de todos os números lidos agora (sem o cache de 60 s do registro): o de um número recém-criado ainda
	 * não está nele. Qualquer falha na leitura devolve o texto como estava (vale a máscara geral).
	 */
	private String semTokensAtuais(String texto) {
		try {
			for (String instancia : jdbc.sql("SELECT instancia FROM numero").query(String.class).list()) {
				if (instancia == null || instancia.isEmpty()) {
					continue;
				}
				String token = webhooks.token(instancia);
				if (PythonTexto.tamanho(token) >= MascaraDoRegistro.MINIMO_DO_SEGREDO && texto.contains(token)) {
					texto = texto.replace(token, MASCARA);
				}
			}
		}
		catch (RuntimeException tabelaAusenteOuSegredoNaoConfigurado) {
			return texto;
		}
		return texto;
	}

	/**
	 * Um documento da lista fixa (arquivo do repositório): só os segredos concretos e as máscaras do gateway e do endpoint, sem os
	 * padrões genéricos (o "Bearer com validade" do manual não pode virar "Bearer ***").
	 */
	public String limparDocumento(String texto) {
		texto = semTokensAtuais(texto);
		for (String valor : doRegistro().segredosPorValor()) {
			if (texto.contains(valor)) {
				texto = texto.replace(valor, MASCARA);
			}
		}
		return endpoint.semSegredo(gateway.semSegredo(texto));
	}

	/**
	 * Mascara cada texto de uma árvore JSON, e também as chaves dos objetos (desvio consciente do Python, spec 17 D7: um segredo usado
	 * como nome de argumento pelo modelo iria cru para as fontes e para a resposta).
	 */
	@SuppressWarnings("unchecked")
	public Object limparArvore(Object valor) {
		if (valor instanceof String texto) {
			return limpar(texto);
		}
		if (valor instanceof List<?> lista) {
			var saida = new ArrayList<Object>(lista.size());
			for (Object item : lista) {
				saida.add(limparArvore(item));
			}
			return saida;
		}
		if (valor instanceof Map<?, ?> mapa) {
			var saida = new LinkedHashMap<String, Object>();
			for (var entrada : ((Map<String, Object>) mapa).entrySet()) {
				saida.put(limpar(entrada.getKey()), limparArvore(entrada.getValue()));
			}
			return saida;
		}
		return valor;
	}

	/** Mascara ANTES de cortar: o corte nunca deixa um prefixo do segredo no fim do texto. Nulo continua nulo. */
	public String cortar(String texto, int limite) {
		if (texto == null) {
			return null;
		}
		texto = limpar(texto);
		if (PythonTexto.tamanho(texto) <= limite) {
			return texto;
		}
		return primeiros(texto, limite) + MARCA_CORTE;
	}

	/** O {@code _cortar} sobre um valor qualquer: só texto é cortado. */
	Object cortarSeTexto(Object valor, int limite) {
		return valor instanceof String texto ? cortar(texto, limite) : valor;
	}

	/**
	 * A saída da ferramenta como o modelo a recebe: o JSON do Python mascarado, dentro do bloco de dados não confiáveis. O {@code <}
	 * vira o texto (barra, u, 0, 0, 3, c): um texto de cliente não fecha a tag nem forja outra.
	 */
	@SuppressWarnings("unchecked")
	public String serializarSaida(String ferramenta, Object dados) {
		String corpo;
		if ("ler_documento".equals(ferramenta) && dados instanceof Map<?, ?> mapa && mapa.containsKey("conteudo")) {
			// Documento do repositório: já passou por limparDocumento, sem os padrões genéricos
			var saida = new LinkedHashMap<String, Object>();
			for (var entrada : ((Map<String, Object>) mapa).entrySet()) {
				if (!"conteudo".equals(entrada.getKey())) {
					saida.put(limpar(entrada.getKey()), limparArvore(entrada.getValue()));
				}
			}
			saida.put("conteudo", mapa.get("conteudo"));
			corpo = JsonDoPythonLido.dumps(saida, false);
		}
		else {
			corpo = limpar(JsonDoPythonLido.dumps(limparArvore(dados), false));
		}
		if (PythonTexto.tamanho(corpo) > MAX_SAIDA_FERRAMENTA) {
			var aviso = new LinkedHashMap<String, Object>();
			aviso.put("aviso", "saída grande demais; cortada");
			aviso.put("inicio", primeiros(corpo, MAX_SAIDA_FERRAMENTA / 2));
			corpo = limpar(JsonDoPythonLido.dumps(aviso, false));
		}
		corpo = corpo.replace("<", "\\u003c");
		return "<" + TAG_DADOS + " ferramenta=\"" + ferramenta + "\">\n" + corpo + "\n</" + TAG_DADOS + ">";
	}

	/** Os primeiros {@code n} pontos de código (a fatia {@code texto[:n]} do Python). */
	static String primeiros(String texto, int n) {
		if (PythonTexto.tamanho(texto) <= n) {
			return texto;
		}
		return texto.substring(0, texto.offsetByCodePoints(0, n));
	}
}
