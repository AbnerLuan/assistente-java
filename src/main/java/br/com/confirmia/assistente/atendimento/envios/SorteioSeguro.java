package br.com.confirmia.assistente.atendimento.envios;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O {@code random.SystemRandom()} do Python. */
@Component
@NoPerfilAtendimento
public class SorteioSeguro implements Sorteio {

	private final SecureRandom aleatorio = new SecureRandom();

	public SorteioSeguro() {
	}

	@Override
	public int randint(int a, int b) {
		return a + aleatorio.nextInt(b - a + 1);
	}
}
