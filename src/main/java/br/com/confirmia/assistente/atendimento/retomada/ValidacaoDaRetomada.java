package br.com.confirmia.assistente.atendimento.retomada;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.atendimento.HorarioComercial;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * As regras do que a clínica pode configurar na retomada (D3), puras. Cada recusa é um {@code 422 {"detail": "<código>"}}: {@code link_na_retomada}
 * (texto com http, https, www. ou domínio), {@code tentativas_invalidas} (mais de 3, dia fora de 1 a 30 ou não crescente, texto vazio ou com mais de
 * 500 caracteres, ou nenhuma com a retomada ligada) e {@code janela_invalida} (fora de 08:00 a 20:00, menos de 2 h, sem dia aberto ou dia desconhecido).
 */
public final class ValidacaoDaRetomada {

	public static final int MAX_TENTATIVAS = 3;
	public static final int MAX_TEXTO = 500;
	public static final int DIA_MAX = 30;
	static final int JANELA_ABRE_A_PARTIR_DE = 8 * 60;
	static final int JANELA_FECHA_ATE = 20 * 60;
	static final int JANELA_MIN_MINUTOS = 2 * 60;
	private static final Pattern HORA = Pattern.compile("([01][0-9]|2[0-3]):([0-5][0-9])");
	/**
	 * Qualquer coisa com cara de link: esquema (http, https), {@code www.}, ou {@code rótulo.TLD} com TLD só de letras (2 ou mais), com ou sem
	 * caminho (cobre {@code linktr.ee}, {@code .clinic}, {@code wa.me} e os encurtadores). Número com ponto ("R$ 1.500", "9.5") não casa: o TLD
	 * precisa começar por letra. O preço de falsos positivos é "Oi.Tudo bem" sem espaço, aceito: link e domínio são o sinal mais óbvio de spam.
	 */
	private static final Pattern LINK = Pattern.compile(
			"(?i)(https?:|www\\.|[\\p{L}\\p{N}_-]+(\\.[\\p{L}\\p{N}_-]+)*\\.[\\p{L}]{2,}(?![\\p{L}\\p{N}]))");

	private ValidacaoDaRetomada() {
	}

	public static boolean temLink(String texto) {
		return LINK.matcher(texto).find();
	}

	/** Valida e devolve as tentativas como serão gravadas (texto sem as pontas). */
	public static List<TentativaDaRetomada> tentativas(List<TentativaDaRetomada> recebidas, boolean ligada) {
		if (recebidas.size() > MAX_TENTATIVAS || (ligada && recebidas.isEmpty())) {
			throw new ErroHttp(422, "tentativas_invalidas");
		}
		var limpas = new ArrayList<TentativaDaRetomada>();
		int anterior = 0;
		for (TentativaDaRetomada t : recebidas) {
			String texto = t.texto() == null ? "" : t.texto().strip();
			if (t.aposDias() < 1 || t.aposDias() > DIA_MAX || t.aposDias() <= anterior || texto.isEmpty()
					|| texto.codePointCount(0, texto.length()) > MAX_TEXTO || temControle(texto)) {
				throw new ErroHttp(422, "tentativas_invalidas");
			}
			if (temLink(texto)) {
				throw new ErroHttp(422, "link_na_retomada");
			}
			anterior = t.aposDias();
			limpas.add(new TentativaDaRetomada(t.aposDias(), texto));
		}
		return limpas;
	}

	private static boolean temControle(String texto) {
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			int tipo = Character.getType(c);
			if (tipo == Character.SURROGATE || (tipo == Character.CONTROL && c != '\n')) {
				return true;
			}
		}
		return false;
	}

	/** Minutos desde 00:00 de um {@code HH:MM}; {@link ErroHttp} {@code janela_invalida} se não for hora. */
	static int minutos(String hora) {
		var m = HORA.matcher(hora == null ? "" : hora);
		if (!m.matches()) {
			throw new ErroHttp(422, "janela_invalida");
		}
		return Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2));
	}

	public static void janela(String inicio, String fim, List<String> dias) {
		int abre = minutos(inicio);
		int fecha = minutos(fim);
		if (abre < JANELA_ABRE_A_PARTIR_DE || fecha > JANELA_FECHA_ATE || fecha - abre < JANELA_MIN_MINUTOS) {
			throw new ErroHttp(422, "janela_invalida");
		}
		if (dias.isEmpty() || !HorarioComercial.DIAS.containsAll(dias) || dias.stream().distinct().count() != dias.size()) {
			throw new ErroHttp(422, "janela_invalida");
		}
	}

	/** Os dias na ordem da semana, sem repetição. */
	public static List<String> diasOrdenados(List<String> dias) {
		return HorarioComercial.DIAS.stream().filter(dias::contains).toList();
	}
}
