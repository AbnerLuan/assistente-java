package br.com.confirmia.assistente.base.whatsapp;

import java.util.Objects;

/**
 * O resultado de um envio (canal.py:99-112). {@code incerto} (falha sem desfecho: a mensagem pode ter saído) e
 * {@code recusado} (a Evolution recusou, não saiu) ficam fora do equals, como o {@code field(compare=False)} do Python.
 */
public record Envio(boolean ok, String waMsgId, boolean incerto, boolean recusado) {

	public Envio(boolean ok, String waMsgId) {
		this(ok, waMsgId, false, false);
	}

	@Override
	public boolean equals(Object outro) {
		return outro instanceof Envio e && ok == e.ok && Objects.equals(waMsgId, e.waMsgId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(ok, waMsgId);
	}
}
