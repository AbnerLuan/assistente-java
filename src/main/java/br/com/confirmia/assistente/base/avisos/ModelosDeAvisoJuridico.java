package br.com.confirmia.assistente.base.avisos;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;

/**
 * Os e-mails dos avisos jurídicos (spec J): texto simples, em HTML e em texto puro, no molde único de {@code ModelosDeEmail} (spec L). Nenhum traz valor em reais nem dado do
 * contato; os links vão por extenso no texto puro.
 */
final class ModelosDeAvisoJuridico {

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
		var blocos = new StringBuilder();
		String abertura = "Recebemos o seu aceite dos documentos abaixo. Guarde este e-mail: ele traz a versão que você aceitou e o link do texto dela.";
		blocos.append(ModelosDeEmail.paragrafo(abertura));
		for (DocumentoAceito d : documentos) {
			linhas.append("- ").append(d.titulo()).append(", versão ").append(d.versao()).append(": ").append(d.link()).append('\n');
			blocos.append(ModelosDeEmail.paragrafoComLink(d.titulo() + ", versão " + d.versao() + ":", d.link()));
		}
		String rodape = "O aceite fica registrado com a data, o IP e a versão. Se não foi você, avise o suporte.";
		String puro = "Aceite registrado\n\n" + abertura + "\n\n" + linhas + "\n" + rodape + "\n";
		return new Email(para, "Deu Retorno: aceite registrado", ModelosDeEmail.html("Aceite registrado", blocos.toString(), null, null, rodape), puro, chave);
	}

	private static Email montar(String para, String assunto, String chave, String titulo, List<String> paragrafos, String botao, String link, String rodape) {
		var blocos = new StringBuilder();
		var puro = new StringBuilder(titulo + "\n\n");
		for (String p : paragrafos) {
			blocos.append(ModelosDeEmail.paragrafo(p));
			puro.append(p).append("\n\n");
		}
		puro.append(rodape).append('\n');
		return new Email(para, assunto, ModelosDeEmail.html(titulo, blocos.toString(), botao, link, rodape), puro.toString(), chave);
	}
}
