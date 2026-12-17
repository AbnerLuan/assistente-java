package br.com.confirmia.assistente.base.email;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;

/**
 * Os e-mails do sistema (spec C, C2, D17; spec L): HTML e texto puro, num molde só com as cores e o logo da marca. Sora e Inter caem para Arial (e-mail não carrega fonte). Nenhum
 * leva o token fora do link; o nome da pessoa entra escapado no HTML.
 */
public final class ModelosDeEmail {

	// As cores do manual da marca (spec L, D2): nenhuma outra
	private static final String AREIA = "#FAF6F0";
	private static final String BRANCO = "#FFFFFF";
	private static final String LINHA = "#E4DBCD";
	private static final String PETROLEO = "#0F2A30";
	private static final String APOIO = "#4A5B5E";
	private static final String CORAL = "#FF5A36";
	private static final String LINK_DE_TEXTO = "#B4320F";
	private static final String TITULO = "font-family:Sora,Arial,sans-serif;";
	private static final String TEXTO = "font-family:Inter,Arial,sans-serif;";
	/** O PNG do logo em 2x (spec L, D3, D9), servido pela rota estática do painel. */
	private static final String LOGO = "https://app.deuretorno.com.br/admin/marca/email/deu-retorno-logo-horizontal-cor.png";

	/** Os dados da empresa (spec CN, CN2): a fonte única é {@code assistente.empresa.*}, entregue na subida por {@link IdentificacaoNosEmails}. */
	private static volatile DadosDaEmpresa empresa = DadosDaEmpresa.PADRAO;

	private ModelosDeEmail() {
	}

	static void usar(DadosDaEmpresa dados) {
		empresa = dados;
	}

	/** Os dados da empresa em uso, para quem monta texto com o e-mail de contato. */
	public static DadosDaEmpresa empresa() {
		return empresa;
	}

	/** O link do e-mail de confirmação: o token vai no fragmento ({@code #t=}), que não chega ao servidor, ao log nem ao Referer (D5). */
	public static Email verificacao(String para, String nome, String link, String chave) {
		return montar(para, "Confirme seu e-mail no Deu Retorno", chave, "Olá, " + nome + "!",
				"Para ativar seu cadastro no Deu Retorno, confirme este e-mail. O link vale por 24 horas e só pode ser usado uma vez.", "Confirmar meu e-mail",
				link,
				"Se não foi você, ignore esta mensagem: nada foi criado.");
	}

	/** Cadastro com um e-mail que já tem conta (D16): nada é criado, e a pessoa recebe o caminho para entrar ou redefinir a senha. */
	public static Email jaTemConta(String para, String linkDeEntrar, String linkDeRedefinir, String chave) {
		return montar(para, "Você já tem conta no Deu Retorno", chave, "Você já tem uma conta",
				"Alguém (talvez você) tentou criar uma conta com este e-mail, que já está cadastrado. Entre com a sua senha; se não lembra dela, redefina em: "
						+ linkDeRedefinir,
				"Entrar", linkDeEntrar, "Se não foi você, ignore esta mensagem.");
	}

	public static Email redefinicao(String para, String link, String chave) {
		return montar(para, "Redefinir a senha do Deu Retorno", chave, "Redefinir sua senha",
				"Recebemos um pedido para redefinir a senha deste e-mail. O link vale por 1 hora e só pode ser usado uma vez.", "Escolher uma senha nova", link,
				"Se não foi você, ignore esta mensagem: sua senha continua a mesma.");
	}

	/** O convite da ativação pela equipe (D12): define a senha do primeiro acesso, válido por 72 horas. */
	public static Email convite(String para, String nome, String link, String chave) {
		return montar(para, "Seu acesso ao Deu Retorno", chave, "Olá, " + nome + "!",
				"A equipe do Deu Retorno criou o seu acesso. Escolha a sua senha para entrar. O link vale por 72 horas e só pode ser usado uma vez.",
				"Definir minha senha", link, "Se você não esperava este convite, ignore esta mensagem.");
	}

	/** O convite para a equipe de uma clínica (spec E): a pessoa escolhe a senha pelo link, válido por 72 horas e de uso único. */
	public static Email conviteDaClinica(String para, String nome, String clinica, String link, String chave) {
		String quem = clinica.replaceAll("\\s+", " ").strip();
		return montar(para, "Convite para o painel do Deu Retorno", chave, "Olá, " + nome + "!",
				"Você foi convidado(a) para usar o painel do Deu Retorno " + (quem.isEmpty() ? "do seu negócio" : "de " + quem)
						+ ". Escolha a sua senha para entrar. O link vale por 72 horas e só pode ser usado uma vez.",
				"Escolher minha senha", link, "Se você não esperava este convite, ignore esta mensagem.");
	}

	/** O aviso à equipe quando a cota de e-mails do período passa de 80% (D17, D20). */
	public static Email avisoDaCota(String para, String periodo, int limite) {
		return montar(para, "Deu Retorno: cota de e-mails em 80%", "cota:" + periodo, "Cota de e-mails em 80%",
				"O período " + periodo + " passou de 80% do limite de " + limite + " e-mails. Ao chegar no limite, os cadastros param de receber e-mail.", null,
				null,
				"Aviso automático.");
	}

	/** O aviso à equipe quando um cliente envia o formulário de ativação (D20): o nome da clínica, o ritmo de aprovação da semana (o "no máximo 5" só avisa) e o link da ficha (spec K1; nenhum dado da pessoa). */
	public static Email cadastroEnviado(String para, String nomeDaClinica, long clienteId, int aprovadosNaSemana, String linkDaFicha) {
		// O nome é texto livre do cliente: uma linha só no assunto (sem quebra de linha) e escapado no HTML
		String clinica = nomeDaClinica.replaceAll("\\s+", " ").strip();
		return montar(para, "Deu Retorno: cadastro enviado por " + clinica, "cadastro-enviado:" + clienteId, "Cadastro enviado",
				clinica + " enviou o cadastro (cliente " + clienteId + "). " + aprovadosNaSemana
						+ " aprovado(s) nos últimos 7 dias. Veja a ficha na fila de cadastros do painel.",
				"Abrir a ficha", linkDaFicha, "Aviso automático.");
	}

	/** O aviso à equipe quando o total diário de cadastros novos estoura (D16, D20): um por dia. */
	public static Email limiteDeCadastros(String para, String dia, int limite) {
		return montar(para, "Deu Retorno: limite diário de cadastros atingido", "limite-cadastros:" + dia, "Limite diário de cadastros",
				"Hoje (" + dia + ") chegamos a " + limite
						+ " cadastros novos. Os próximos recebem \"cadastro indisponível\" até amanhã. Se não foi você, vale olhar se há abuso.",
				null, null,
				"Aviso automático, um por dia.");
	}

	/** O aviso à equipe de um lead novo do site (spec LD, P6): nome, tipo de negócio, faixa e o link da tela. Nunca leva o número (fica só no painel). */
	public static Email leadNovo(String para, long id, String nome, String nicho, String faixa, String linkDaTela) {
		// O nome é texto livre de quem preencheu o formulário: uma linha só e escapado no HTML
		String quem = nome.replaceAll("\\s+", " ").strip();
		return montar(para, "Deu Retorno: lead novo no site", "lead-novo:" + id, "Lead novo no site",
				quem + " deixou o contato no site. Tipo de negócio: " + nicho + ". Mensagens por dia: " + faixa
						+ ". O WhatsApp está na tela de leads do painel.",
				"Abrir os leads", linkDaTela, "Aviso automático, um por lead novo.");
	}

	/** O aviso à equipe quando o total diário de leads do site estoura (spec LD, P5): um por dia. */
	public static Email limiteDeLeads(String para, String dia, int limite) {
		return montar(para, "Deu Retorno: limite diário de leads do site atingido", "limite-leads:" + dia, "Limite diário de leads do site",
				"Hoje (" + dia + ") o formulário do site chegou a " + limite
						+ " envios. Os próximos não são gravados até amanhã. Se não foi você, vale olhar se há abuso.",
				null, null, "Aviso automático, um por dia.");
	}

	/**
	 * O e-mail ao cliente quando a equipe aprova o cadastro (D11): o link do painel. O remetente é {@code nao-responda@}, então o rodapé não pede resposta: manda "falar com a gente" pelo
	 * e-mail de contato e, se configurado, pelo WhatsApp (spec Q1, A4). Com {@code emTeste} (a aprovação criou a assinatura em teste), diz que o teste de 30 dias começa hoje.
	 */
	public static Email contaAtivada(String para, String nome, String link, String chave, boolean emTeste, @Nullable String whatsapp) {
		String texto = "Entre no painel e conecte o seu WhatsApp. Leva 2 minutos, com o celular na mão."
				+ (emTeste ? " Seu teste grátis de 30 dias começa hoje." : "");
		String rodape = "Em caso de dúvida, fale com a gente: " + (whatsapp == null ? "" : "WhatsApp https://wa.me/" + whatsapp + " ou ") + "e-mail "
				+ empresa.email() + ".";
		return montar(para, "Sua conta no Deu Retorno foi ativada", chave, "Sua conta está ativa, " + nome + "!", texto, "Entrar no painel", link, rodape);
	}

	/** O e-mail neutro quando a equipe recusa o cadastro (D10): nunca leva o motivo interno. */
	public static Email cadastroRecusado(String para, String nome, String chave) {
		return montar(para, "Sobre o seu cadastro no Deu Retorno", chave, "Olá, " + nome + "!",
				"Não conseguimos ativar a sua conta agora. Se quiser conversar sobre isso, fale com a gente: " + empresa.email() + ".", null, null,
				"Aviso automático.");
	}

	/** O alerta à equipe sobre um cliente (spec L, antes montado à mão em {@code AlertasDaEquipe}): o texto e o botão para a ficha. O assunto e a chave vêm prontos. */
	public static Email alertaDaEquipe(String para, String assunto, String texto, String linkDaFicha, String chave) {
		return montar(para, assunto, chave, "Cliente precisa de atenção", texto, "Abrir a ficha do cliente", linkDaFicha, "Aviso automático.");
	}

	/** Um aviso simples da cobrança (spec A, D16), à equipe ou ao responsável: título e texto já prontos, sem botão. Nunca leva documento, link de fatura nem dado de cartão. */
	public static Email aviso(String para, String assunto, String chave, String titulo, String texto) {
		return montar(para, assunto, chave, titulo, texto, null, null, "Aviso automático.");
	}

	private static Email montar(String para, String assunto, String chave, String titulo, String texto, @Nullable String botao, @Nullable String link,
			String rodape) {
		String html = html(titulo, paragrafo(texto), botao, link, rodape);
		String puro = titulo + "\n\n" + texto + "\n" + (link == null ? "" : "\n" + botao + ": " + link + "\n") + "\n" + rodape + "\n";
		return new Email(para, assunto, html, puro, chave);
	}

	/**
	 * O molde único de todos os e-mails do sistema (spec L, D2 a D5): faixa do topo com o logo, cartão branco com título, blocos, botão coral opcional (com o endereço também em texto) e
	 * o rodapé da marca. Tabelas e CSS inline, que é o que Gmail, Outlook e Apple Mail entendem. Os blocos já vêm em HTML (use {@link #paragrafo} e {@link #paragrafoComLink}); o
	 * título, o botão, o link e o rodapé são escapados aqui.
	 */
	public static String html(String titulo, String blocosHtml, @Nullable String botao, @Nullable String link, String rodape) {
		var h = new StringBuilder(2048);
		h.append("<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
				.append("<meta name=\"color-scheme\" content=\"light only\"><meta name=\"supported-color-schemes\" content=\"light only\"><title>")
				.append(escapar(titulo))
				.append("</title></head><body style=\"margin:0;padding:0;background-color:").append(AREIA).append("\">")
				.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"").append(AREIA)
				.append("\" style=\"background-color:").append(AREIA).append("\"><tr><td align=\"center\" style=\"padding:24px 12px\">")
				.append("<table role=\"presentation\" width=\"560\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"width:100%;max-width:560px\">")
				.append("<tr><td align=\"left\" style=\"padding:0 0 20px 4px\"><img src=\"").append(LOGO).append("\" alt=\"Deu Retorno\" width=\"140\" ")
				.append("style=\"display:block;border:0;width:140px;max-width:140px;height:auto\"></td></tr>")
				.append("<tr><td bgcolor=\"").append(BRANCO).append("\" style=\"background-color:").append(BRANCO).append(";border:1px solid ").append(LINHA)
				.append(";border-radius:12px;padding:32px;").append(TEXTO).append("font-size:16px;line-height:1.5;color:").append(PETROLEO).append("\">")
				.append("<h1 style=\"margin:0 0 16px;").append(TITULO).append("font-size:22px;line-height:1.3;font-weight:700;color:").append(PETROLEO)
				.append("\">")
				.append(escapar(titulo)).append("</h1>").append(blocosHtml);
		if (link != null) {
			// Botão "à prova de bala": o fundo está na célula, não no link (o Outlook ignora o fundo do <a>); 14 + 20 + 14 = 48 px de altura
			h.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:24px 0 8px\"><tr><td bgcolor=\"")
					.append(CORAL)
					.append("\" style=\"background-color:").append(CORAL).append(";border-radius:8px\"><a href=\"").append(escapar(link))
					.append("\" style=\"display:inline-block;padding:14px 28px;").append(TEXTO).append("font-size:16px;line-height:20px;font-weight:700;color:")
					.append(PETROLEO)
					.append(";text-decoration:none\">").append(escapar(botao == null ? "" : botao)).append("</a></td></tr></table>")
					.append("<p style=\"margin:8px 0 0;font-size:13px;line-height:1.4;color:").append(APOIO)
					.append("\">Se o botão não abrir, copie este endereço: <a href=\"")
					.append(escapar(link)).append("\" style=\"color:").append(LINK_DE_TEXTO).append(";word-break:break-all\">").append(escapar(link))
					.append("</a></p>");
		}
		h.append("<p style=\"margin:24px 0 0;font-size:13px;line-height:1.4;color:").append(APOIO).append("\">").append(escapar(rodape))
				.append("</p></td></tr>")
				.append("<tr><td style=\"padding:20px 4px 0;").append(TEXTO).append("font-size:12px;line-height:1.5;color:").append(APOIO)
				.append("\">Deu Retorno · Atendimento que dá retorno.<br>")
				.append(escapar(empresa.email())).append("</td></tr>")
				// Spec CN, CN2: a identificação da empresa, uma linha menor abaixo do rodapé
				.append("<tr><td style=\"padding:8px 4px 0;").append(TEXTO).append("font-size:11px;line-height:1.5;color:").append(APOIO)
				.append("\" data-empresa>")
				.append(escapar(empresa.linhaDoEmail())).append("</td></tr></table></td></tr></table></body></html>");
		return h.toString();
	}

	/** Um parágrafo do cartão (texto escapado). */
	public static String paragrafo(String texto) {
		return "<p style=\"margin:0 0 16px\">" + escapar(texto) + "</p>";
	}

	/** Um parágrafo que termina num link de texto em coral 700 (texto e link escapados). */
	public static String paragrafoComLink(String texto, String link) {
		return "<p style=\"margin:0 0 16px\">" + escapar(texto) + " <a href=\"" + escapar(link) + "\" style=\"color:" + LINK_DE_TEXTO
				+ ";word-break:break-all\">" + escapar(link)
				+ "</a></p>";
	}

	private static String escapar(String texto) {
		return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
