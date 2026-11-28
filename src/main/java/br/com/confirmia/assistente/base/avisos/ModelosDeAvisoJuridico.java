package br.com.confirmia.assistente.base.avisos;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import br.com.confirmia.assistente.base.email.Email;

/**
 * Os e-mails dos avisos jurídicos (spec J): texto simples, em HTML e em texto puro, no estilo de {@code ModelosDeEmail}. Nenhum traz valor em reais nem dado do
 * contato; os links vão por extenso no texto puro.
 */
final class ModelosDeAvisoJuridico {

	private static final String COR = "#0f766e";
	private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu");

	/** Um documento aceito: o título, a versão e o link da versão. */
	record DocumentoAceito(String titulo, String versao, String link) {
	}

	private ModelosDeAvisoJuridico() {
	}

	/** O aviso de 3 dias antes do fim do teste: o dia do fim, o que acontece depois (termo do teste, §3 e §4) e os links do painel e do termo. */
	static Email fimDoTeste(String para, LocalDate fim, String linkDoPainel, String linkDoTermo, String chave) {
		String fimTexto = fim.format(DATA);
		String depoisTexto = fim.plusDays(1).format(DATA);
		var paragrafos = List.of("O seu teste gratuito do Deu Retorno termina em " + fimTexto + " (faltam 3 dias).",
				"Se você não cancelar até " + fimTexto + ", a assinatura começa em " + depoisTexto + ", com a primeira cobrança do plano que você contratou. "
						+ "Depois da primeira cobrança você ainda tem 7 dias para desistir e receber tudo de volta.",
				"Para cancelar sem custo, fale com o nosso suporte antes do fim do teste. O que vale está no termo do teste: " + linkDoTermo,
				"Acompanhe o seu teste no painel: " + linkDoPainel);
		return montar(para, "Seu teste do Deu Retorno termina em " + fimTexto, chave, "Faltam 3 dias para o fim do seu teste", paragrafos, "Abrir o painel",
				linkDoPainel,
				"Aviso automático. Este e-mail só é enviado uma vez.");
	}

	/** A confirmação do aceite: cada documento com a versão e o link do texto aceito. */
	static Email confirmacaoDoAceite(String para, List<DocumentoAceito> documentos, String chave) {
		var linhas = new StringBuilder();
		var html = new StringBuilder();
		for (DocumentoAceito d : documentos) {
			linhas.append("- ").append(d.titulo()).append(", versão ").append(d.versao()).append(": ").append(d.link()).append('\n');
			html.append("<li>").append(escapar(d.titulo())).append(", versão ").append(escapar(d.versao())).append(": <a href=\"").append(escapar(d.link()))
					.append("\">")
					.append(escapar(d.link())).append("</a></li>");
		}
		String abertura = "Recebemos o seu aceite dos documentos abaixo. Guarde este e-mail: ele traz a versão que você aceitou e o link do texto dela.";
		String puro = "Aceite registrado\n\n" + abertura + "\n\n" + linhas
				+ "\nO aceite fica registrado com a data, o IP e a versão. Se não foi você, avise o suporte.\n";
		String corpo = "<div style=\"font-family:Inter,Arial,sans-serif;max-width:520px;margin:0 auto;padding:24px;color:#1f2937\">"
				+ "<p style=\"font-family:Sora,Arial,sans-serif;font-size:18px;font-weight:700;color:" + COR + "\">Deu Retorno</p>"
				+ "<h1 style=\"font-family:Sora,Arial,sans-serif;font-size:20px\">Aceite registrado</h1><p>" + escapar(abertura) + "</p><ul>" + html + "</ul>"
				+ "<p style=\"font-size:12px;color:#6b7280\">O aceite fica registrado com a data, o IP e a versão. Se não foi você, avise o suporte.</p></div>";
		return new Email(para, "Deu Retorno: aceite registrado", corpo, puro, chave);
	}

	private static Email montar(String para, String assunto, String chave, String titulo, List<String> paragrafos, String botao, String link, String rodape) {
		var html = new StringBuilder("<div style=\"font-family:Inter,Arial,sans-serif;max-width:520px;margin:0 auto;padding:24px;color:#1f2937\">"
				+ "<p style=\"font-family:Sora,Arial,sans-serif;font-size:18px;font-weight:700;color:" + COR + "\">Deu Retorno</p>"
				+ "<h1 style=\"font-family:Sora,Arial,sans-serif;font-size:20px\">" + escapar(titulo) + "</h1>");
		var puro = new StringBuilder(titulo + "\n\n");
		for (String p : paragrafos) {
			html.append("<p>").append(escapar(p)).append("</p>");
			puro.append(p).append("\n\n");
		}
		html.append("<p><a href=\"").append(escapar(link)).append("\" style=\"display:inline-block;background:").append(COR)
				.append(";color:#fff;padding:12px 20px;border-radius:8px;text-decoration:none\">").append(escapar(botao)).append("</a></p>")
				.append("<p style=\"font-size:12px;color:#6b7280\">").append(escapar(rodape)).append("</p></div>");
		puro.append(rodape).append('\n');
		return new Email(para, assunto, html.toString(), puro.toString(), chave);
	}

	private static String escapar(String texto) {
		return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
