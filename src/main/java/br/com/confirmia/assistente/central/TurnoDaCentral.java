package br.com.confirmia.assistente.central;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import br.com.confirmia.assistente.nucleo.PythonTexto;

/**
 * Um turno por resposta do agente (central.py:104-158): a base da {@code Idempotency-Key} ({@code <id da mensagem>:<n>}) e o
 * que o turno guarda. Mutável, e só a thread da mensagem mexe nele (o laço roda as ferramentas em sequência).
 */
final class TurnoDaCentral {

	private static final int LIMITE_CHAVE = 100;

	final String base;
	/** Só com o id da mensagem a reentrega do webhook cai nas mesmas chaves. */
	final boolean deterministico;
	int escritas;
	int desfazeres;
	/** Um desfazer-último sem desfecho conhecido: nenhum outro roda neste turno. */
	boolean desfazerIncerto;
	/** Escrita sem desfecho conhecido (assinatura para chave): a nova tentativa idêntica reusa a chave. */
	final Map<String, String> pendentes = new LinkedHashMap<>();

	TurnoDaCentral(String base, boolean deterministico) {
		this.base = base;
		this.deterministico = deterministico;
	}

	static TurnoDaCentral novo(String mensagemId) {
		return new TurnoDaCentral(baseDaChave(mensagemId), mensagemId != null && !mensagemId.isEmpty());
	}

	/** Surrogate solto lança: o {@code encode()} do Python levanta UnicodeEncodeError. */
	static String baseDaChave(String mensagemId) {
		if (mensagemId == null || mensagemId.isEmpty()) {
			return UUID.randomUUID().toString().replace("-", "");
		}
		if (PythonTexto.temSurrogateSolto(mensagemId)) {
			throw new IllegalArgumentException("'utf-8' codec can't encode character: surrogates not allowed");
		}
		boolean visivel = mensagemId.chars().allMatch(c -> c >= 0x20 && c <= 0x7E);
		if (PythonTexto.tamanho(mensagemId) > LIMITE_CHAVE - 10 || !visivel) {
			try {
				var resumo = MessageDigest.getInstance("SHA-256").digest(mensagemId.getBytes(StandardCharsets.UTF_8));
				return HexFormat.of().formatHex(resumo);
			}
			catch (NoSuchAlgorithmException impossivel) {
				throw new IllegalStateException(impossivel);
			}
		}
		return mensagemId;
	}

	String numerar() {
		escritas++;
		return base + ":" + escritas;
	}
}
