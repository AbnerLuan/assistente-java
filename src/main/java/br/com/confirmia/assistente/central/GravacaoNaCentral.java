package br.com.confirmia.assistente.central;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;

/** As escritas com {@code Idempotency-Key} (central.py:374-440): {@code Gravado}, {@code _gravar} e {@code _escrever}. */
final class GravacaoNaCentral {

	private static final Set<String> CAMPOS_DECIMAIS = Set.of("valor", "pesoKg", "cinturaCm", "distanciaKm");

	/** O que a Central gravou (ou já tinha gravado). */
	record Gravado(String descricao, String chave, boolean replay, boolean reutilizada, Object id) {
	}

	private final ClienteDaCentral cliente;
	private final Supplier<TurnoDaCentral> turnoAtual;

	GravacaoNaCentral(ClienteDaCentral cliente, Supplier<TurnoDaCentral> turnoAtual) {
		this.cliente = cliente;
		this.turnoAtual = turnoAtual;
	}

	/** POST com Idempotency-Key. {@code corpo} nulo não manda corpo nenhum. */
	Gravado gravar(String caminho, String rotulo, Map<String, Object> corpo) {
		return gravar("POST", caminho, rotulo, corpo);
	}

	/** POST, PUT, PATCH ou DELETE com Idempotency-Key: o método entra na assinatura, e PATCH e DELETE no mesmo id não dividem chave. */
	Gravado gravar(String metodo, String caminho, String rotulo, Map<String, Object> corpo) {
		TurnoDaCentral turno = turnoAtual.get();
		String assinatura = metodo + " " + caminho + PyValor.dumps(corpo, false, ", ", ": ", true, true);
		String chave = turno.chavePendente(assinatura);
		if (chave == null || chave.isEmpty()) {
			chave = turno.numerar();
		}
		// Pendente até um desfecho conhecido: timeout, queda, 5xx, 3xx e 429 não dizem se a Central gravou, e a nova tentativa
		// idêntica no turno tem que ir com a mesma chave
		turno.guardarPendente(assinatura, chave);
		var resposta = cliente.chamar(metodo, caminho, rotulo, corpo, null, chave, "gravado", false);
		if (resposta.status() != 429) {
			turno.esquecerPendente(assinatura);
		}
		var corpoDaResposta = resposta.mapa();
		if (resposta.status() == 409 && "chave_reutilizada".equals(corpoDaResposta.get("erro"))) {
			// Reentrega da mesma mensagem com outro corpo: o que vale é o que já foi gravado
			var original = PyValor.mapa(corpoDaResposta.get("original"));
			String chaveOriginal = PyValor.texto(original.get("chave"));
			return new Gravado(PyValor.texto(original.get("descricao")), chaveOriginal.isEmpty() ? chave : chaveOriginal, true, true,
					idDe(original));
		}
		if (resposta.status() >= 400) {
			throw new ErroCentral(TextoDoErro.de(corpoDaResposta, resposta.status()));
		}
		boolean replay = "true".equals(vazioSeNulo(resposta.cabecalho("Idempotent-Replay")).toLowerCase(java.util.Locale.ROOT));
		String chaveDaResposta = PyValor.texto(corpoDaResposta.get("chave"));
		return new Gravado(PyValor.texto(corpoDaResposta.get("descricao")), chaveDaResposta.isEmpty() ? chave : chaveDaResposta, replay,
				false, idDe(corpoDaResposta));
	}

	private static String vazioSeNulo(String valor) {
		return valor == null ? "" : valor;
	}

	static Object idDe(Map<String, Object> corpo) {
		Object id = corpo.get("id");
		return PyValor.ehInt(id) ? id : null;
	}

	String escrever(String caminho, Map<String, JsonNode> campos, Set<String> permitidos) {
		var desconhecidos = new TreeSet<>(PyValor.POR_PONTO_DE_CODIGO);
		for (String nome : campos.keySet()) {
			if (!permitidos.contains(nome)) {
				desconhecidos.add(nome);
			}
		}
		if (!desconhecidos.isEmpty()) {
			throw new ErroCentral("Campos que a Central não aceita aqui: " + String.join(", ", desconhecidos) + ".");
		}
		var corpo = new LinkedHashMap<String, Object>();
		for (var campo : campos.entrySet()) {
			JsonNode valor = campo.getValue();
			if (valor == null || valor.isNull() || (valor.isString() && PythonTexto.strip(valor.asString()).isEmpty())) {
				continue;
			}
			corpo.put(campo.getKey(), CAMPOS_DECIMAIS.contains(campo.getKey()) ? ValoresDaCentral.canonico(ValoresDaCentral.decimal(valor))
					: PyValor.de(valor));
		}
		Gravado gravado = gravar(caminho, caminho, corpo);
		if (gravado.reutilizada()) {
			String descricao = gravado.descricao().isEmpty() ? "registro anterior desta mesma mensagem" : gravado.descricao();
			return "Já estava lançado na Central (esta mensagem já tinha sido processada): " + descricao + ". Chave: " + gravado.chave()
					+ ". Não lance de novo.";
		}
		String inicio = gravado.replay() ? "Já estava lançado na Central" : "Lançado na Central";
		return inicio + ": " + (gravado.descricao().isEmpty() ? "registro feito" : gravado.descricao()) + ". Chave (para central_desfazer): "
				+ gravado.chave();
	}
}
