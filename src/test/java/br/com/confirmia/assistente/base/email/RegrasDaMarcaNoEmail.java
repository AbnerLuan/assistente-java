package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** As regras da marca (spec L, CAL.1 a CAL.4) que valem para o HTML e o texto de qualquer e-mail do sistema; usadas pelos testes dos modelos e dos avisos jurídicos. */
public final class RegrasDaMarcaNoEmail {

	/** As cores do manual (D2): areia, branco, linha, petróleo, cinza-petróleo, coral e coral 700. */
	public static final Set<String> CORES_DO_MANUAL = Set.of("#faf6f0", "#ffffff", "#e4dbcd", "#0f2a30", "#4a5b5e", "#ff5a36", "#b4320f");
	public static final String LOGO = "https://app.deuretorno.com.br/admin/marca/email/deu-retorno-logo-horizontal-cor.png";

	private static final Pattern COR = Pattern.compile("#[0-9a-fA-F]{3,8}\\b");

	private RegrasDaMarcaNoEmail() {
	}

	public static void conferir(String nome, Email e) {
		String html = e.html();
		// CAL.1
		assertThat(html).as(nome).doesNotContainIgnoringCase("#0f766e").doesNotContainIgnoringCase("rgb(");
		Matcher m = COR.matcher(html);
		int achadas = 0;
		while (m.find()) {
			achadas++;
			assertThat(CORES_DO_MANUAL).as(nome + " cor " + m.group()).contains(m.group().toLowerCase(Locale.ROOT));
		}
		assertThat(achadas).as(nome + " usa as cores").isPositive();
		// CAL.2
		assertThat(html).as(nome).contains("<img src=\"" + LOGO + "\"").contains("alt=\"Deu Retorno\"").contains("Deu Retorno · Atendimento que dá retorno.")
				.contains(ModelosDeEmail.empresa().email());
		// CAL.3
		int botoes = contar(html, "bgcolor=\"#FF5A36\"");
		assertThat(botoes).as(nome + " botões").isLessThanOrEqualTo(1);
		if (botoes == 1) {
			assertThat(html).as(nome).containsPattern("bgcolor=\"#FF5A36\"[^>]*>\\s*<a [^>]*color:#0F2A30");
		}
		// CAL.4
		assertThat(html.toLowerCase(Locale.ROOT)).as(nome).doesNotContain("responda");
		assertThat(e.texto().toLowerCase(Locale.ROOT)).as(nome).doesNotContain("responda");
		assertThat(html).as(nome).doesNotContainIgnoringCase("clínica").doesNotContainIgnoringCase("clinica");
	}

	/** O botão e o endereço do link em texto (CAL.2): o endereço aparece como href do botão e de novo como texto. */
	public static void conferirLinkEmTexto(String nome, Email e, String link) {
		String escapado = link.replace("&", "&amp;");
		assertThat(contar(e.html(), ">" + escapado + "</a>")).as(nome + " link em texto").isEqualTo(1);
		assertThat(e.html()).as(nome).contains("href=\"" + escapado + "\"");
	}

	static int contar(String texto, String trecho) {
		int n = 0;
		for (int i = texto.indexOf(trecho); i >= 0; i = texto.indexOf(trecho, i + trecho.length())) {
			n++;
		}
		return n;
	}
}
