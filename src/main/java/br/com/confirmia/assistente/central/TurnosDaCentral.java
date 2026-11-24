package br.com.confirmia.assistente.central;

import java.time.Clock;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * O turno da resposta em curso nesta thread. O laço do agente roda as ferramentas em sequência na thread da mensagem, entre
 * {@link #iniciar} e {@link #encerrar}; turnos aninhados voltam ao anterior ao encerrar. Fora de um turno cada escrita vale por um
 * turno novo e aleatório ({@link #atualOuNovo}), e o desfazer-último enxerga "sem turno" ({@link #atual}).
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class TurnosDaCentral {

	/** O turno anterior, que o {@link #encerrar} restaura. */
	record Marcador(@Nullable TurnoDaCentral anterior) {
	}

	private final ThreadLocal<TurnoDaCentral> turno = new ThreadLocal<>();
	private final Clock relogio;

	TurnosDaCentral(Clock relogio) {
		this.relogio = relogio;
	}

	@Nullable
	TurnoDaCentral atual() {
		return turno.get();
	}

	TurnoDaCentral atualOuNovo() {
		TurnoDaCentral atual = turno.get();
		return atual != null ? atual : TurnoDaCentral.novo(null, relogio);
	}

	Marcador iniciar(@Nullable String mensagemId) {
		// Antes de guardar: um id que não codifica (surrogate solto) falha sem deixar turno pendurado
		var novo = TurnoDaCentral.novo(mensagemId, relogio);
		var marcador = new Marcador(turno.get());
		turno.set(novo);
		return marcador;
	}

	void encerrar(Object marcador) {
		if (marcador instanceof Marcador m) {
			if (m.anterior() == null) {
				turno.remove();
			}
			else {
				turno.set(m.anterior());
			}
		}
	}
}
