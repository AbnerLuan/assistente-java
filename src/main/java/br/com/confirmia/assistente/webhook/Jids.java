package br.com.confirmia.assistente.webhook;

import java.text.Normalizer;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.nucleo.ErroHttp;
import br.com.confirmia.assistente.nucleo.PythonTexto;
import tools.jackson.databind.JsonNode;

/**
 * jid_valido, resolver_jid, resolver_autor, identidade, telefone/lid do jid e limpar_nome (spec 03), portados de
 * whatsapp.py, canal.py e roteamento.py:262-285. Os padrões usam [0-9], nunca \d: dígito Unicode não é jid.
 */
public final class Jids {

	private static final Pattern PESSOA = Pattern.compile("[0-9]+@s\\.whatsapp\\.net");
	// Grupos antigos têm o formato <criador>-<timestamp>@g.us
	private static final Pattern GRUPO = Pattern.compile("[0-9]+(-[0-9]+)?@g\\.us");
	private static final Pattern TELEFONE = Pattern.compile("([0-9]{8,20})(?::[0-9]+)?@s\\.whatsapp\\.net");
	private static final Pattern LID = Pattern.compile("([0-9]{1,30})(?::[0-9]+)?@lid");

	static final int LIMITE_NOME = 60;
	// O WhatsApp aceita nome feito só destes: parece em branco, mas não é espaço nem categoria C
	public static final String PREENCHIMENTOS_INVISIVEIS = "ᅟᅠ឴឵⠀ㅤﾠ𝅙";
	// ZWNJ e ZWJ montam emojis compostos e a grafia de persa e línguas índicas
	private static final String JUNTORES = "‌‍";
	// Pontuação do cabeçalho de fala "[carimbo] (…NNNN) Nome:", inclusive a de largura total
	private static final String PONTUACAO_DE_CABECALHO = "[]():…［］（）：";
	private static final String APOSTROFOS = "‘’";
	// Sinais parecidos que nem a categoria nem a NFKC pegam
	private static final String CONFUSAVEIS_DE_CABECALHO = "ːˑ˸∶꞉ꓽ։׃܃܄"
			+ "᠄⁚⸵⦂፡፥᛬ः꛴" + "‥⋮⋯⋰⋱᠁⁝"
			+ "⁖⸽";

	private Jids() {
	}

	public static boolean valido(String jid) {
		return jid != null && (PESSOA.matcher(jid).matches() || GRUPO.matcher(jid).matches());
	}

	/**
	 * normalizar_jid (rotas.py:1072): strip do Python; só dígitos viram {@code <dígitos>@s.whatsapp.net}; o resultado
	 * tem de ser um jid válido, senão 422.
	 */
	public static String normalizar(String jid) {
		String limpo = PythonTexto.strip(jid);
		if (!limpo.isEmpty() && limpo.chars().allMatch(c -> c >= '0' && c <= '9')) {
			limpo += "@s.whatsapp.net";
		}
		if (!valido(limpo)) {
			throw new ErroHttp(422, "jid deve ser só dígitos, <número>@s.whatsapp.net ou <id>@g.us");
		}
		return limpo;
	}

	/** O texto, se o nó for texto; o Python confere isinstance(str) antes de usar. */
	private static String texto(JsonNode no) {
		return no != null && no.isString() ? no.asString() : null;
	}

	/** "" quando não dá para endereçar (status@broadcast, canais, parte local vazia, lixo). */
	public static String resolverJid(JsonNode key) {
		String jid = texto(key.get("remoteJid"));
		// Contatos novos chegam como "<id>@lid"; o telefone real vem em remoteJidAlt
		if (jid != null && jid.endsWith("@lid")) {
			jid = texto(key.get("remoteJidAlt"));
		}
		return valido(jid) ? jid : "";
	}

	/** "" quando o autor é inválido (só informativo: a mensagem segue, e "" nunca é admin). */
	public static String resolverAutor(JsonNode key, String jid) {
		if (!jid.endsWith("@g.us")) {
			return jid;
		}
		String autor = texto(key.get("participant"));
		if (autor != null && autor.endsWith("@lid")) {
			autor = texto(key.get("participantAlt"));
		}
		return valido(autor) && autor.endsWith("@s.whatsapp.net") ? autor : "";
	}

	/** canal.identidade: a forma comparável de um jid (null se não houver); grupo, broadcast e lixo viram null. */
	public static String identidade(String jid) {
		if (jid == null) {
			return null;
		}
		var lid = LID.matcher(jid);
		if (lid.matches()) {
			return lid.group(1) + "@lid";
		}
		String telefone = telefoneDoJid(jid);
		return telefone == null ? null : telefone + "@s.whatsapp.net";
	}

	/** Só os dígitos de "5511...@s.whatsapp.net" (ou com o aparelho, ":12"); "<id>@lid", grupo e lixo viram null. */
	public static String telefoneDoJid(String jid) {
		if (jid == null) {
			return null;
		}
		var casou = TELEFONE.matcher(jid);
		return casou.matches() ? casou.group(1) : null;
	}

	/** "<id>@lid" de um wuid que venha na forma de LID; telefone e lixo viram null. */
	public static String lidDoJid(String jid) {
		String id = identidade(jid);
		return id != null && id.endsWith("@lid") ? id : null;
	}

	/** Limpa pushName e apelido, que entram no prompt: quebra de linha ou controle forjaria outra fala. */
	public static String limparNome(String nome) {
		var limpo = new StringBuilder();
		nome.codePoints().forEach(c -> {
			boolean controle = tipoComecaComC(Character.getType(c)) && JUNTORES.indexOf(c) < 0;
			limpo.appendCodePoint(ehEspaco(c) || imitaCabecalho(c) || controle ? ' ' : c);
		});
		// Letras estilizadas e de largura total viram as comuns; o que era sinal já saiu acima
		String normalizado = Normalizer.normalize(limpo, Normalizer.Form.NFKC);
		String junto = String.join(" ", dividirPorEspaco(normalizado));
		int[] pontos = junto.codePoints().limit(LIMITE_NOME).toArray();
		String cortado = aparar(new String(pontos, 0, pontos.length));
		return cortado.codePoints().anyMatch(Jids::visivel) ? cortado : "";
	}

	/** str.isspace do Python: categoria Zs ou direção WS, B ou S. */
	private static boolean ehEspaco(int c) {
		if (Character.getType(c) == Character.SPACE_SEPARATOR) {
			return true;
		}
		byte direcao = Character.getDirectionality(c);
		return direcao == Character.DIRECTIONALITY_WHITESPACE || direcao == Character.DIRECTIONALITY_PARAGRAPH_SEPARATOR
				|| direcao == Character.DIRECTIONALITY_SEGMENT_SEPARATOR;
	}

	private static boolean tipoComecaComC(int tipo) {
		return tipo == Character.CONTROL || tipo == Character.FORMAT || tipo == Character.SURROGATE
				|| tipo == Character.PRIVATE_USE || tipo == Character.UNASSIGNED;
	}

	private static boolean tipoDeParentese(int tipo) {
		return tipo == Character.START_PUNCTUATION || tipo == Character.END_PUNCTUATION
				|| tipo == Character.INITIAL_QUOTE_PUNCTUATION || tipo == Character.FINAL_QUOTE_PUNCTUATION;
	}

	private static boolean sinalDeCabecalho(int c) {
		return PONTUACAO_DE_CABECALHO.indexOf(c) >= 0 || CONFUSAVEIS_DE_CABECALHO.indexOf(c) >= 0
				|| (c >= 0x239B && c <= 0x23AD)
				|| (c > 0x7f && tipoDeParentese(Character.getType(c)) && APOSTROFOS.indexOf(c) < 0);
	}

	private static boolean imitaCabecalho(int c) {
		if (sinalDeCabecalho(c)) {
			return true;
		}
		String letra = new String(Character.toChars(c));
		String compat = Normalizer.normalize(letra, Normalizer.Form.NFKC);
		if (compat.equals(letra)) {
			return false;
		}
		// A NFKC leva ︙ e o próprio … a "...": sem barrar antes, a reticência passaria como pontos
		return compat.codePoints().anyMatch(Jids::sinalDeCabecalho) || compat.chars().allMatch(ch -> ch == '.');
	}

	private static boolean visivel(int c) {
		int tipo = Character.getType(c);
		boolean marca = tipo == Character.NON_SPACING_MARK || tipo == Character.ENCLOSING_MARK
				|| tipo == Character.COMBINING_SPACING_MARK;
		return !ehEspaco(c) && !tipoComecaComC(tipo) && !marca && PREENCHIMENTOS_INVISIVEIS.indexOf(c) < 0;
	}

	private static java.util.List<String> dividirPorEspaco(String texto) {
		var partes = new java.util.ArrayList<String>();
		var atual = new StringBuilder();
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			if (ehEspaco(c)) {
				if (!atual.isEmpty()) {
					partes.add(atual.toString());
					atual.setLength(0);
				}
			}
			else {
				atual.appendCodePoint(c);
			}
		}
		if (!atual.isEmpty()) {
			partes.add(atual.toString());
		}
		return partes;
	}

	private static String aparar(String texto) {
		int[] pontos = texto.codePoints().toArray();
		int ini = 0;
		int fim = pontos.length;
		while (ini < fim && ehEspaco(pontos[ini])) {
			ini++;
		}
		while (fim > ini && ehEspaco(pontos[fim - 1])) {
			fim--;
		}
		return new String(pontos, ini, fim - ini);
	}
}
