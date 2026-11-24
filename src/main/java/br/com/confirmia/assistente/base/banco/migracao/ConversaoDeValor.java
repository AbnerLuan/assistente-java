package br.com.confirmia.assistente.base.banco.migracao;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Converte o valor cru que o SQLite devolve para o tipo da coluna do PostgreSQL (V1). O SQLite aceita qualquer valor em qualquer coluna;
 * o PostgreSQL não. Valor fora do tipo lança {@link ForaDoTipo} com o MOTIVO (nunca o valor): quem chama acrescenta tabela, linha e coluna.
 * Nada é descartado, ajustado nem adivinhado: texto vazio numa data, 2 num boolean ou JSON quebrado falham.
 */
final class ConversaoDeValor {

	/** O valor não cabe no tipo; {@code motivo} não carrega conteúdo. */
	static final class ForaDoTipo extends Exception {

		private static final long serialVersionUID = 1L;

		ForaDoTipo(String motivo) {
			super(motivo);
		}
	}

	/** Um JSON lido: o texto como veio (vai para o jsonb) e a forma canônica (para a conferência). */
	record Json(String texto, String canonico) {
	}

	/**
	 * AAAA-MM-DD, "T" ou espaço, HH:MM com segundos e fração (1 a 9 dígitos) opcionais, e deslocamento opcional (Z, +HH:MM ou +HHMM). Sem
	 * deslocamento vale o fuso da instalação (parâmetro do migrador).
	 */
	private static final Pattern DATA = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?"
			+ "(Z|[+-]\\d{2}:?\\d{2})?");

	private static final Pattern DIA = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})(?:[T ].*)?");

	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

	private ConversaoDeValor() {
	}

	/** O valor no tipo da coluna: String, Long, Boolean, Double, Instant (em microssegundos, o que o PostgreSQL guarda) ou {@link Json}. */
	static @Nullable Object converter(TipoDaColuna tipo, @Nullable Object cru, ZoneId fuso) throws ForaDoTipo {
		if (cru == null) {
			return null;
		}
		return switch (tipo) {
			case TEXTO -> texto(cru);
			case INTEIRO -> inteiro(cru);
			case BOOLEANO -> booleano(cru);
			case REAL -> real(cru);
			case INSTANTE -> instante(cru, fuso);
			case DATA -> data(cru);
			case JSON -> json(cru, false);
			case JSONB -> json(cru, true);
		};
	}

	private static String texto(Object cru) throws ForaDoTipo {
		if (!(cru instanceof String texto)) {
			throw new ForaDoTipo("esperava texto e veio " + tipoDoSqlite(cru));
		}
		semCaractereProibido(texto);
		return texto;
	}

	/** O PostgreSQL não grava o NUL em text, e um surrogate sem par não é UTF-8. */
	private static void semCaractereProibido(String texto) throws ForaDoTipo {
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c == 0) {
				throw new ForaDoTipo("texto com o caractere NUL, que o PostgreSQL não grava");
			}
			if (Character.isHighSurrogate(c) && i + 1 < texto.length() && Character.isLowSurrogate(texto.charAt(i + 1))) {
				i++;
			}
			else if (Character.isSurrogate(c)) {
				throw new ForaDoTipo("texto com surrogate sem par");
			}
		}
	}

	private static Long inteiro(Object cru) throws ForaDoTipo {
		if (cru instanceof Long || cru instanceof Integer || cru instanceof Short || cru instanceof Byte) {
			return ((Number) cru).longValue();
		}
		throw new ForaDoTipo("esperava inteiro e veio " + tipoDoSqlite(cru));
	}

	private static Boolean booleano(Object cru) throws ForaDoTipo {
		if (cru instanceof Long || cru instanceof Integer || cru instanceof Short || cru instanceof Byte) {
			long valor = ((Number) cru).longValue();
			if (valor == 0 || valor == 1) {
				return valor == 1;
			}
			throw new ForaDoTipo("boolean fora de 0 e 1");
		}
		throw new ForaDoTipo("esperava 0 ou 1 e veio " + tipoDoSqlite(cru));
	}

	private static Double real(Object cru) throws ForaDoTipo {
		if (cru instanceof Number numero && !(cru instanceof java.math.BigDecimal) && !(cru instanceof java.math.BigInteger)) {
			return numero.doubleValue();
		}
		throw new ForaDoTipo("esperava número e veio " + tipoDoSqlite(cru));
	}

	/** Só o dia (conversa.limite_avisado_em): AAAA-MM-DD, ou uma data com hora, da qual vale o dia como foi escrito. */
	private static String data(Object cru) throws ForaDoTipo {
		if (!(cru instanceof String texto)) {
			throw new ForaDoTipo("esperava data em texto e veio " + tipoDoSqlite(cru));
		}
		Matcher m = DIA.matcher(texto);
		if (!m.matches()) {
			throw new ForaDoTipo("dia fora do formato AAAA-MM-DD");
		}
		try {
			return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))).toString();
		}
		catch (DateTimeException invalida) {
			throw new ForaDoTipo("data que não existe no calendário");
		}
	}

	private static Instant instante(Object cru, ZoneId fuso) throws ForaDoTipo {
		if (!(cru instanceof String texto)) {
			throw new ForaDoTipo("esperava data em texto e veio " + tipoDoSqlite(cru));
		}
		Matcher m = DATA.matcher(texto);
		if (!m.matches()) {
			throw new ForaDoTipo("data fora do formato AAAA-MM-DD[T ]HH:MM[:SS[.fração]][deslocamento]");
		}
		try {
			int fracao = m.group(7) == null ? 0 : Integer.parseInt((m.group(7) + "000000000").substring(0, 9));
			var local = LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
					Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), m.group(6) == null ? 0 : Integer.parseInt(m.group(6)), fracao);
			String deslocamento = m.group(8);
			Instant instante;
			if (deslocamento == null) {
				instante = ZonedDateTime.of(local, fuso).toInstant();
			}
			else if (deslocamento.equals("Z")) {
				instante = local.toInstant(ZoneOffset.UTC);
			}
			else {
				instante = local
						.toInstant(ZoneOffset.of(deslocamento.length() == 5 ? deslocamento.substring(0, 3) + ":" + deslocamento.substring(3) : deslocamento));
			}
			return instante.truncatedTo(ChronoUnit.MICROS);
		}
		catch (DateTimeException | NumberFormatException invalida) {
			throw new ForaDoTipo("data que não existe no calendário");
		}
	}

	/** A coluna json guarda o texto como veio (aceita o escape de NUL, barra-u-0000); o jsonb não grava o NUL. */
	private static Json json(Object cru, boolean jsonb) throws ForaDoTipo {
		if (!(cru instanceof String texto)) {
			throw new ForaDoTipo("esperava JSON em texto e veio " + tipoDoSqlite(cru));
		}
		JsonNode no;
		try {
			no = JSON.readTree(texto);
		}
		catch (JacksonException invalido) {
			// A mensagem do Jackson cita um trecho do JSON: fica de fora
			throw new ForaDoTipo("JSON inválido");
		}
		if (no == null || no.isMissingNode()) {
			throw new ForaDoTipo("JSON vazio");
		}
		if (jsonb && comNul(no)) {
			throw new ForaDoTipo("JSON com o caractere NUL, que o jsonb não grava");
		}
		return new Json(texto, FormaCanonica.json(no));
	}

	private static boolean comNul(JsonNode no) {
		if (no.isString()) {
			return no.stringValue().indexOf(0) >= 0;
		}
		for (var campo : no.properties()) {
			if (campo.getKey().indexOf(0) >= 0 || comNul(campo.getValue())) {
				return true;
			}
		}
		for (var item : no) {
			if (!no.isObject() && comNul(item)) {
				return true;
			}
		}
		return false;
	}

	/** O tipo do valor que o SQLite devolveu, para a mensagem. */
	private static String tipoDoSqlite(Object cru) {
		if (cru instanceof byte[]) {
			return "BLOB";
		}
		if (cru instanceof Double || cru instanceof Float) {
			return "REAL";
		}
		return cru instanceof String ? "texto" : "outro tipo";
	}

	/** A leitura do JSON que o PostgreSQL devolve do jsonb, na mesma forma canônica. */
	static String canonicoDoJson(String texto) {
		return FormaCanonica.json(JSON.readTree(texto));
	}
}
