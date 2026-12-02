package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * A regra "fora do horário de atendimento" que a agenda recebe de fora (AG8, DG8.3): o atendimento a implementa com o {@code horario_json} do número, e a agenda não depende dele. Devolve a
 * categoria do momento (a primeira que se aplica: feriado, fim de semana, noite) ou {@code null} se o momento está dentro do horário, ou se o número não tem horário configurado (não se
 * inventa horário).
 */
@FunctionalInterface
public interface ForaDoHorario {

	/** Por que o momento está fora do horário. */
	enum Categoria {
		FERIADO, FIM_DE_SEMANA, NOITE
	}

	@Nullable
	Categoria categoria(long numeroId, Instant quando);

	/** Nada conta como fora do horário (quem ainda não tem a regra). */
	ForaDoHorario NUNCA = (numeroId, quando) -> null;
}
