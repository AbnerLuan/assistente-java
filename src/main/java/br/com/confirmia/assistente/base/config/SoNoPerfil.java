package br.com.confirmia.assistente.base.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Condições de bean pelo perfil da instalação ({@code assistente.perfil}, a mesma leitura do {@link Perfil}). */
public final class SoNoPerfil {

	private SoNoPerfil() {
	}

	private static boolean atendimento(ConditionContext contexto) {
		String valor = contexto.getEnvironment().getProperty("assistente.perfil", Perfil.PESSOAL);
		return Perfil.ATENDIMENTO.equals(valor == null ? "" : valor.strip());
	}

	/** O bean só existe no PESSOAL (o padrão). */
	public static final class Pessoal implements Condition {

		@Override
		public boolean matches(ConditionContext contexto, AnnotatedTypeMetadata metadados) {
			return !atendimento(contexto);
		}
	}

	/** O bean só existe no ATENDIMENTO. */
	public static final class Atendimento implements Condition {

		@Override
		public boolean matches(ConditionContext contexto, AnnotatedTypeMetadata metadados) {
			return atendimento(contexto);
		}
	}
}
