package br.com.confirmia.assistente.base.email;

import org.jspecify.annotations.Nullable;

/**
 * Os e-mails do cadastro (spec C, C2, D17): texto simples, em HTML e em texto puro, com a marca. Sora e Inter caem para as fontes do sistema (e-mail não carrega fonte). Nenhum
 * leva o token fora do link; o nome da pessoa entra escapado no HTML.
 */
public final class ModelosDeEmail {

	private static final String COR = "#0f766e";

	private ModelosDeEmail() {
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

	/** O e-mail de contato da Deu Retorno (spec U4, D15): o mesmo que o painel mostra na espera; público. */
	public static final String EMAIL_DE_CONTATO = "contato@deuretorno.com.br";

	/**
	 * O e-mail ao cliente quando a equipe aprova o cadastro (D11): o link do painel. O remetente é {@code nao-responda@}, então o rodapé não pede resposta: manda "falar com a gente" pelo
	 * e-mail de contato e, se configurado, pelo WhatsApp (spec Q1, A4). Com {@code emTeste} (a aprovação criou a assinatura em teste), diz que o teste de 30 dias começa hoje.
	 */
	public static Email contaAtivada(String para, String nome, String link, String chave, boolean emTeste, @Nullable String whatsapp) {
		String texto = "A equipe do Deu Retorno ativou a sua conta. Entre no painel e conecte o seu WhatsApp quando estiver com o celular na mão."
				+ (emTeste ? " Seu teste de 30 dias começa hoje." : "");
		String rodape = "Em caso de dúvida, fale com a gente: " + (whatsapp == null ? "" : "WhatsApp https://wa.me/" + whatsapp + " ou ") + "e-mail "
				+ EMAIL_DE_CONTATO + ".";
		return montar(para, "Sua conta no Deu Retorno foi ativada", chave, "Olá, " + nome + "!", texto, "Entrar no painel", link, rodape);
	}

	/** O e-mail neutro quando a equipe recusa o cadastro (D10): nunca leva o motivo interno. */
	public static Email cadastroRecusado(String para, String nome, String chave) {
		return montar(para, "Sobre o seu cadastro no Deu Retorno", chave, "Olá, " + nome + "!",
				"Não conseguimos ativar a sua conta agora. Se quiser conversar sobre isso, responda esta mensagem.", null, null, "Aviso automático.");
	}

	/** Um aviso simples da cobrança (spec A, D16), à equipe ou ao responsável: título e texto já prontos, sem botão. Nunca leva documento, link de fatura nem dado de cartão. */
	public static Email aviso(String para, String assunto, String chave, String titulo, String texto) {
		return montar(para, assunto, chave, titulo, texto, null, null, "Aviso automático.");
	}

	private static Email montar(String para, String assunto, String chave, String titulo, String texto, @Nullable String botao, @Nullable String link,
			String rodape) {
		String html = "<div style=\"font-family:Inter,Arial,sans-serif;max-width:520px;margin:0 auto;padding:24px;color:#1f2937\">"
				+ "<p style=\"font-family:Sora,Arial,sans-serif;font-size:18px;font-weight:700;color:" + COR + "\">Deu Retorno</p>"
				+ "<h1 style=\"font-family:Sora,Arial,sans-serif;font-size:20px\">" + escapar(titulo) + "</h1><p>" + escapar(texto) + "</p>"
				+ (link == null ? "" : "<p><a href=\"" + escapar(link) + "\" style=\"display:inline-block;background:" + COR
						+ ";color:#fff;padding:12px 20px;border-radius:8px;text-decoration:none\">" + escapar(botao == null ? "" : botao)
						+ "</a></p><p style=\"font-size:12px;color:#6b7280\">"
						+ escapar(link) + "</p>")
				+ "<p style=\"font-size:12px;color:#6b7280\">" + escapar(rodape) + "</p></div>";
		String puro = titulo + "\n\n" + texto + "\n" + (link == null ? "" : "\n" + botao + ": " + link + "\n") + "\n" + rodape + "\n";
		return new Email(para, assunto, html, puro, chave);
	}

	private static String escapar(String texto) {
		return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
