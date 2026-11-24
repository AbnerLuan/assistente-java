package br.com.confirmia.assistente.central;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * Um turno por resposta do agente (central.py:104-158): a base da {@code Idempotency-Key} ({@code <id da mensagem>:<n>}) e o
 * que o turno guarda. Mutável, e só a thread da mensagem mexe nele (o laço roda as ferramentas em sequência).
 */
final class TurnoDaCentral {

	private static final int LIMITE_CHAVE = 100;

	final String base;
	/** Só com o id da mensagem a reentrega do webhook cai nas mesmas chaves. */
	final boolean deterministico;
	private int escritas;
	private int desfazeres;
	/** Um desfazer-último sem desfecho conhecido: nenhum outro roda neste turno. */
	private boolean desfazerIncerto;
	/** Escrita sem desfecho conhecido (assinatura para chave): a nova tentativa idêntica reusa a chave. Só os testes leem direto. */
	final Map<String, String> pendentes = new LinkedHashMap<>();
	/** "Hoje" em São Paulo, congelado no início do turno: uma retentativa depois da meia-noite mantém a data e a chave. */
	final LocalDate hoje;

	TurnoDaCentral(String base, boolean deterministico, LocalDate hoje) {
		this.base = base;
		this.deterministico = deterministico;
		this.hoje = hoje;
	}

	static TurnoDaCentral novo(@Nullable String mensagemId, Clock relogio) {
		return new TurnoDaCentral(baseDaChave(mensagemId), mensagemId != null && !mensagemId.isEmpty(),
				LocalDate.now(relogio.withZone(FusoDaCentral.SAO_PAULO)));
	}

	/** Surrogate solto lança: o {@code encode()} do Python levanta UnicodeEncodeError. */
	static String baseDaChave(@Nullable String mensagemId) {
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

	/** A ordem do desfazer-último na resposta, como a das escritas: "desfaz os dois últimos" continua valendo. */
	String numerarDesfazer() {
		desfazeres++;
		return base + ":" + desfazeres;
	}

	boolean desfazerIncerto() {
		return desfazerIncerto;
	}

	void marcarDesfazerIncerto() {
		desfazerIncerto = true;
	}

	/** A chave da escrita sem desfecho conhecido com esta assinatura (null se não há). */
	@Nullable
	String chavePendente(String assinatura) {
		return pendentes.get(assinatura);
	}

	void guardarPendente(String assinatura, String chave) {
		pendentes.put(assinatura, chave);
	}

	void esquecerPendente(String assinatura) {
		pendentes.remove(assinatura);
	}
}
