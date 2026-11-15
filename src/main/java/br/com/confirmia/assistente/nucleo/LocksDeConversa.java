package br.com.confirmia.assistente.nucleo;

import java.time.Duration;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

/** Lock por conversa (numero_id, jid), justo e não reentrante (spec 03, D3). Esqueleto: a entrega implementa. */
@Component
public class LocksDeConversa {

	public <T> T comLock(long numeroId, String jid, Supplier<T> acao) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	/** Com espera máxima: lança ConversaOcupada no prazo, sem deixar a vaga presa. */
	public <T> T comLock(long numeroId, String jid, Duration espera, Supplier<T> acao) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	public boolean ocupado(long numeroId, String jid) {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}

	public int quantos() {
		throw new UnsupportedOperationException("spec 03: a implementar");
	}
}
