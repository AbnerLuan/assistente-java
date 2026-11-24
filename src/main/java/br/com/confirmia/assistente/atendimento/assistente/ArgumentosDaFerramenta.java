package br.com.confirmia.assistente.atendimento.assistente;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import br.com.confirmia.assistente.base.tempo.FromIsoFormat;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * A validação dos argumentos das ferramentas (at.py:199-251), com os textos do Python: o modelo recebe o erro legível e tenta de
 * novo. Estático e sem Spring. Os inteiros chegam como {@link BigInteger} (o parser do JSON não perde dígitos), mas {@code Integer}
 * e {@code Long} também valem. Bool não é inteiro, como no Python.
 */
public final class ArgumentosDaFerramenta {

	/** Vira {@code {"erro": ...}} para o modelo, nunca exceção. */
	public static class ArgumentoInvalido extends RuntimeException {

		public ArgumentoInvalido(String mensagem) {
			super(mensagem, null, false, false);
		}
	}

	public record Periodo(String desde, String ate) {
	}

	public static final int DIAS_MAXIMOS_DO_PERIODO = 7;
	private static final Duration PERIODO_PADRAO = Duration.ofHours(24);
	private static final DateTimeFormatter MILISSEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	private ArgumentosDaFerramenta() {
	}

	/** O {@code _inteiro}: ausente vale o padrão, nulo explícito vale nulo (o {@code args.get(nome, padrao)} do Python). */
	public static Long inteiro(Map<String, Object> args, String nome, long minimo, long maximo, Long padrao) {
		Object valor = args.containsKey(nome) ? args.get(nome) : padrao;
		if (valor == null) {
			return null;
		}
		BigInteger numero;
		if (valor instanceof BigInteger b) {
			numero = b;
		}
		else if (valor instanceof Integer || valor instanceof Long || valor instanceof Short || valor instanceof Byte) {
			numero = BigInteger.valueOf(((Number) valor).longValue());
		}
		else {
			throw new ArgumentoInvalido(nome + " precisa ser um número inteiro");
		}
		if (numero.compareTo(BigInteger.valueOf(minimo)) < 0 || numero.compareTo(BigInteger.valueOf(maximo)) > 0) {
			throw new ArgumentoInvalido(nome + " precisa estar entre " + minimo + " e " + maximo);
		}
		return numero.longValue();
	}

	/** O {@code _texto}: nulo e vazio valem nulo; o tamanho conta pontos de código. */
	public static String texto(Map<String, Object> args, String nome, int maximo) {
		Object valor = args.get(nome);
		if (valor == null || "".equals(valor)) {
			return null;
		}
		if (!(valor instanceof String texto)) {
			throw new ArgumentoInvalido(nome + " precisa ser um texto");
		}
		if (PythonTexto.tamanho(texto) > maximo) {
			throw new ArgumentoInvalido(nome + " passa de " + maximo + " caracteres");
		}
		return texto;
	}

	/**
	 * O {@code _instante}: o {@code datetime.fromisoformat} sobre o texto sem os espaços do Python. Com fuso, converte para a zona e tira o
	 * fuso; {@code ate} só com data (até 10 caracteres) ganha um dia. Sair de 0001-9999 é o {@code OverflowError} do Python (um
	 * {@link ArithmeticException}, que não é {@link ArgumentoInvalido}).
	 */
	public static LocalDateTime instante(String texto, String nome, boolean fimDoDia, ZoneId zona) {
		String limpo = PythonTexto.strip(texto);
		FromIsoFormat.Momento lido;
		try {
			lido = FromIsoFormat.ler(limpo);
		}
		catch (IllegalArgumentException invalido) {
			throw new ArgumentoInvalido(nome + " precisa ser uma data ISO (2026-11-01 ou 2026-11-01T14:00:00)");
		}
		LocalDateTime momento = lido.comFuso() ? FromIsoFormat.noFuso(lido, zona) : lido.local();
		momento = momento.plusNanos(lido.micro() * 1000L);
		if (!lido.comFuso() && fimDoDia && PythonTexto.tamanho(limpo) <= 10) {
			momento = momento.plusDays(1);
			conferirAno(momento);
		}
		return momento;
	}

	/** (desde, ate) no formato do banco, com as 24 h até agora por padrão e no máximo 7 dias de período. */
	public static Periodo periodo(Map<String, Object> args, Clock relogio) {
		String ateTexto = texto(args, "ate", 40);
		String desdeTexto = texto(args, "desde", 40);
		ZoneId zona = relogio.getZone();
		LocalDateTime ate = ateTexto != null ? instante(ateTexto, "ate", true, zona) : LocalDateTime.now(relogio);
		LocalDateTime desde;
		if (desdeTexto != null) {
			desde = instante(desdeTexto, "desde", false, zona);
		}
		else {
			desde = ate.minus(PERIODO_PADRAO);
			conferirAno(desde);
		}
		if (desde.isAfter(ate)) {
			throw new ArgumentoInvalido("desde é depois de ate");
		}
		if (Duration.between(desde, ate).compareTo(Duration.ofDays(DIAS_MAXIMOS_DO_PERIODO)) > 0) {
			throw new ArgumentoInvalido("o período pode ter no máximo " + DIAS_MAXIMOS_DO_PERIODO + " dias");
		}
		return new Periodo(desde.format(MILISSEGUNDOS), ate.format(MILISSEGUNDOS));
	}

	private static void conferirAno(LocalDateTime momento) {
		if (momento.getYear() < 1 || momento.getYear() > 9999) {
			throw new ArithmeticException("date value out of range");
		}
	}

	/** O {@code _final_do_telefone}: {@code ...} e os 4 últimos dígitos do {@code str.isdigit} do Python (não o {@code \d}). */
	public static String finalDoTelefone(String telefone) {
		if (telefone == null) {
			return null;
		}
		var digitos = new StringBuilder();
		telefone.codePoints().filter(ArgumentosDaFerramenta::ehDigitoDoPython).forEach(digitos::appendCodePoint);
		if (digitos.length() == 0) {
			return null;
		}
		int total = digitos.codePointCount(0, digitos.length());
		int inicio = digitos.offsetByCodePoints(0, Math.max(0, total - 4));
		return "..." + digitos.substring(inicio);
	}

	/** {@code str.isdigit()}: dígito decimal (Nd) ou dígito de outra forma (sobrescritos, subscritos, circulados). */
	static boolean ehDigitoDoPython(int c) {
		if (Character.isDigit(c)) {
			return true;
		}
		return c == 0xB2 || c == 0xB3 || c == 0xB9 || c == 0x2070 || (c >= 0x2074 && c <= 0x2079) || (c >= 0x2080 && c <= 0x2089)
				|| (c >= 0x2460 && c <= 0x2468) || (c >= 0x2474 && c <= 0x247C) || (c >= 0x2488 && c <= 0x2490) || c == 0x24EA
				|| (c >= 0x24F5 && c <= 0x24FD) || c == 0x24FF || (c >= 0x2776 && c <= 0x277E) || (c >= 0x2780 && c <= 0x2788)
				|| (c >= 0x278A && c <= 0x2792) || (c >= 0x1F100 && c <= 0x1F10A);
	}
}
