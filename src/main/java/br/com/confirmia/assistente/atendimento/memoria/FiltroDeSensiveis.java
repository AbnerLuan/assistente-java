package br.com.confirmia.assistente.atendimento.memoria;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * O filtro de dado sensível da memória do contato (spec M, D2). A memória guarda só o que serve ao atendimento (como a pessoa prefere ser chamada, interesse, preferência de dia e
 * horário, objeção, próximo passo); nunca saúde, documento, dado financeiro, religião, orientação, menor de idade nem, por prudência, origem racial, opinião política, filiação
 * sindical, dado biométrico ou genético (art. 5º, II, da LGPD). "Interesse em limpeza de pele" passa; "tem rosácea" não.
 *
 * <p>
 * Roda em código, depois do modelo e antes de gravar e de pôr no prompt: o prompt da extração pede, mas quem garante é este filtro. Na dúvida ele descarta (um fato a menos custa
 * pouco; um dado sensível guardado, muito). O texto é comparado sem acento e em minúsculas. Sem estado: só funções.
 */
public final class FiltroDeSensiveis {

	/** O tamanho máximo de um fato (o CHECK da tabela). */
	public static final int LIMITE_DO_FATO = 200;

	/** Começos de palavra: casam a palavra e as suas flexões ({@code alergi} pega alergia, alérgica...). */
	private static final List<String> PREFIXOS = List.of(
			// saúde
			"alergi", "alergic", "gravida", "gravidez", "gestan", "gestac", "gestando", "amamenta", "lactante", "diabet", "hipertens", "pressao alta",
			"pressao arterial", "cancer", "tumor",
			"hepatite", "depress", "ansiedad", "transtorno", "bipolar", "esquizofren", "autis", "tdah", "epilep", "asma", "bronquite", "rinite", "dermatite",
			"psoriase",
			"rosacea", "vitiligo", "melasma", "acne", "doenc", "doent", "diagnostic", "sintoma", "medicament", "remedio", "medicacao", "antibiotic",
			"anticoncepcional",
			"tratamento medico", "cirurgi", "cirurgic", "internad", "internac", "hospital", "exame", "laudo", "biopsia", "quimioterapia", "radioterapia",
			"enxaqueca",
			"colesterol", "insulina", "tireoide", "lupus", "queloide", "cicatrizacao", "pele sensivel", "sensibilidade", "problema de saude", "condicao medica",
			"deficiencia",
			"cadeirante", "tabagis", "dependencia quimica", "usa droga", "uso de droga", "psiquiatr", "psicolog", "prontuario",
			// documento
			"cpf", "cnpj", "passaporte", "titulo de eleitor", "carteira de identidade", "carteira de motorista", "certidao", "documento",
			// financeiro
			"cartao", "cvv", "conta bancaria", "agencia bancaria", "chave pix", "salario", "renda", "rendimento", "remuneracao", "contracheque", "holerite",
			"divida",
			"devendo", "emprestimo", "financiamento", "serasa", "negativad", "cheque", "saldo", "investiment", "patrimonio", "imposto de renda",
			"limite de credito",
			"score de credito", "dados bancarios",
			// religião
			"religia", "catolic", "evangelic", "protestant", "espirita", "umbanda", "candomble", "muculman", "islam", "judeu", "judaism", "budis", "hindu",
			"ateu", "ateismo",
			"igreja", "templo", "testemunha de jeova", "mormon", "crente",
			// orientação e identidade
			"homossexual", "heterossexual", "bissexual", "pansexual", "assexual", "lesbica", "lgbt", "orientacao sexual", "transgenero", "transexual",
			"travesti",
			"nao binari", "identidade de genero", "homoafetiv", "vida sexual",
			// menor de idade
			"menor de idade", "menor de 18", "crianca", "adolescente", "recem nascid",
			// outros dados sensíveis (LGPD, art. 5º, II)
			"etnia", "origem racial", "pele negra", "indigena", "opiniao politica", "partido", "eleicao", "sindicat", "biometri", "genetic",
			"reconhecimento facial");

	/** Palavras inteiras (curtas demais para valer como começo de palavra). */
	private static final List<String> PALAVRAS = List.of("rg", "cnh", "hiv", "aids", "gay", "dna", "raca", "pix", "missa", "culto", "pastor", "pastora",
			"padre", "spc", "bebe", "bebes", "trans");

	private static final Pattern DOS_PREFIXOS = Pattern.compile("(?<![a-z0-9])(?:" + String.join("|", PREFIXOS.stream().map(Pattern::quote).toList()) + ")");
	private static final Pattern DAS_PALAVRAS = Pattern.compile("(?<![a-z0-9])(?:" + String.join("|", PALAVRAS) + ")(?![a-z0-9])");
	private static final Pattern CPF = Pattern.compile("(?<!\\d)\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}(?!\\d)");
	private static final Pattern CNPJ = Pattern.compile("(?<!\\d)\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2}(?!\\d)");
	private static final Pattern RG = Pattern.compile("(?<!\\d)\\d{1,2}\\.\\d{3}\\.\\d{3}-[0-9x](?![0-9a-z])");
	private static final Pattern POSSIVEL_CARTAO = Pattern.compile("(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)");
	private static final Pattern IDADE = Pattern.compile("(?<![a-z0-9])(\\d{1,2}) (?:anos|aninhos)(?![a-z0-9])");
	private static final Pattern MESES_DE_VIDA = Pattern.compile("(?<![a-z0-9])\\d{1,2} (?:meses|mesinhos)(?![a-z0-9])");
	private static final Pattern FRASES = Pattern.compile("(?<=[.!?;])\\s+|\\R+");

	private FiltroDeSensiveis() {
	}

	/** Sem acento e em minúsculas. */
	static String normalizar(String texto) {
		return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
	}

	/** O texto tem (ou parece ter) dado sensível? Vazio não tem. */
	public static boolean sensivel(@Nullable String texto) {
		if (texto == null || texto.isBlank()) {
			return false;
		}
		String n = normalizar(texto);
		if (DOS_PREFIXOS.matcher(n).find() || DAS_PALAVRAS.matcher(n).find() || CPF.matcher(n).find() || CNPJ.matcher(n).find() || RG.matcher(n).find()
				|| MESES_DE_VIDA.matcher(n).find()) {
			return true;
		}
		Matcher idade = IDADE.matcher(n);
		while (idade.find()) {
			if (Integer.parseInt(idade.group(1)) < 18) {
				return true;
			}
		}
		Matcher cartao = POSSIVEL_CARTAO.matcher(n);
		while (cartao.find()) {
			String digitos = cartao.group().replaceAll("[ -]", "");
			// Telefone brasileiro com DDI (55 + DDD + número, 12 ou 13 dígitos) não é cartão, mesmo que a soma feche
			boolean telefone = digitos.startsWith("55") && digitos.length() <= 13;
			if (!telefone && luhn(digitos)) {
				return true;
			}
		}
		return false;
	}

	/** A soma de verificação dos números de cartão: só o que a passa é tratado como cartão (telefone e protocolo, em geral, não). */
	private static boolean luhn(String digitos) {
		int soma = 0;
		boolean dobrar = false;
		for (int i = digitos.length() - 1; i >= 0; i--) {
			int d = digitos.charAt(i) - '0';
			if (dobrar) {
				d *= 2;
				if (d > 9) {
					d -= 9;
				}
			}
			soma += d;
			dobrar = !dobrar;
		}
		return soma % 10 == 0;
	}

	/** Um fato como pode ser guardado (sem espaços nas pontas, até {@link #LIMITE_DO_FATO} caracteres), ou nulo se está vazio ou é sensível. */
	public static @Nullable String fatoPermitido(@Nullable String texto) {
		if (texto == null) {
			return null;
		}
		String limpo = texto.strip().replaceAll("\\s+", " ");
		if (limpo.isEmpty() || sensivel(limpo)) {
			return null;
		}
		return limpo.length() <= LIMITE_DO_FATO ? limpo : limpo.substring(0, LIMITE_DO_FATO).strip();
	}

	private static final Pattern NOME = Pattern.compile("\\p{L}[\\p{L} .'-]{0,39}");

	/** Um nome preferido como pode ser guardado e usado em texto ({nome}): só letras, espaço, ponto, apóstrofo e hífen, até 40, sem dado sensível; ou nulo. */
	public static @Nullable String nomePermitido(@Nullable String texto) {
		if (texto == null) {
			return null;
		}
		String limpo = texto.strip().replaceAll("\\s+", " ");
		return NOME.matcher(limpo).matches() && !sensivel(limpo) ? limpo : null;
	}

	/** O texto corrido (o "sobre a pessoa" e o resumo) sem as frases sensíveis, em até {@code limite} caracteres. */
	public static String textoPermitido(@Nullable String texto, int limite) {
		if (texto == null || texto.isBlank()) {
			return "";
		}
		var mantidas = new ArrayList<String>();
		for (String frase : FRASES.splitAsStream(texto.strip()).toList()) {
			String f = frase.strip();
			if (!f.isEmpty() && !sensivel(f)) {
				mantidas.add(f);
			}
		}
		String junto = String.join(" ", mantidas).replaceAll("\\s+", " ");
		return junto.length() <= limite ? junto : junto.substring(0, limite).strip();
	}
}
