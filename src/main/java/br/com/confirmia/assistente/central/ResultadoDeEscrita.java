package br.com.confirmia.assistente.central;

import java.util.Locale;
import java.util.regex.Pattern;

/** O texto das escritas novas (central.py:1313-1330): "nada mudou" vem primeiro, depois 409, replay e gravado. */
final class ResultadoDeEscrita {

	private static final String NADA_MUDOU = "nada mudou";
	private static final Pattern PREFIXO = Pattern.compile("^[\\W_]+", Pattern.UNICODE_CHARACTER_CLASS);

	private ResultadoDeEscrita() {
	}

	static String de(GravacaoNaCentral.Gravado gravado, String vazio) {
		String descricao = !gravado.descricao().isEmpty() ? gravado.descricao()
				: gravado.reutilizada() ? "a operação original desta mensagem" : vazio;
		if (PREFIXO.matcher(descricao).replaceFirst("").toLowerCase(Locale.ROOT).startsWith(NADA_MUDOU)) {
			// 200 sem gravar nada: vai como veio, sem dizer que gravou (nem num replay)
			return descricao;
		}
		if (gravado.reutilizada()) {
			return "Já estava feito na Central (esta mensagem já tinha sido processada): " + descricao + ". Chave: " + gravado.chave()
					+ ". Não repita.";
		}
		if (gravado.replay()) {
			return "Já estava feito na Central (repetição desta mesma mensagem): " + descricao + ". Chave: " + gravado.chave()
					+ ". Não repita.";
		}
		return "Feito na Central: " + descricao + ". Chave (para central_desfazer): " + gravado.chave();
	}
}
