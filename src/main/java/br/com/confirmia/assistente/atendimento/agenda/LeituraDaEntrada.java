package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/** A leitura estrita da entrada de uma ferramenta do grupo (AG7): campo a mais, tipo errado ou valor fora da faixa lançam {@link ArgumentoInvalido}, que a ferramenta devolve como {@code argumentos_invalidos}. */
final class LeituraDaEntrada {

	/** Entrada fora do esquema. */
	static final class ArgumentoInvalido extends RuntimeException {

		ArgumentoInvalido() {
			super(null, null, false, false);
		}
	}

	private LeituraDaEntrada() {
	}

	static void soCampos(JsonNode entrada, Set<String> permitidos) {
		if (entrada == null || !entrada.isObject()) {
			throw new ArgumentoInvalido();
		}
		for (String nome : entrada.propertyNames()) {
			if (!permitidos.contains(nome)) {
				throw new ArgumentoInvalido();
			}
		}
	}

	static long inteiro(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		if (v == null || !v.isIntegralNumber() || !v.canConvertToLong() || v.asLong() < 1) {
			throw new ArgumentoInvalido();
		}
		return v.asLong();
	}

	static @Nullable Long inteiroOpcional(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		return v == null || v.isNull() ? null : inteiro(entrada, campo);
	}

	static String texto(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		if (v == null || !v.isString()) {
			throw new ArgumentoInvalido();
		}
		return v.asString();
	}

	static @Nullable String textoOpcional(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		return v == null || v.isNull() ? null : texto(entrada, campo);
	}

	static boolean booleano(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		if (v == null || !v.isBoolean()) {
			throw new ArgumentoInvalido();
		}
		return v.asBoolean();
	}

	/** O instante ISO 8601 com fuso; sem fuso ({@code 2026-12-12T15:00}), vale o da agenda. */
	static Instant instante(JsonNode entrada, String campo, ZoneId fuso) {
		String valor = texto(entrada, campo).strip();
		try {
			return OffsetDateTime.parse(valor).toInstant();
		}
		catch (DateTimeParseException naoEOffset) {
			try {
				return ZonedDateTime.parse(valor).toInstant();
			}
			catch (DateTimeParseException naoEZonado) {
				try {
					return LocalDateTime.parse(valor).atZone(fuso).toInstant();
				}
				catch (DateTimeParseException invalido) {
					throw new ArgumentoInvalido();
				}
			}
		}
	}

	static LocalDate data(JsonNode entrada, String campo) {
		try {
			return LocalDate.parse(texto(entrada, campo).strip());
		}
		catch (DateTimeParseException invalida) {
			throw new ArgumentoInvalido();
		}
	}
}
