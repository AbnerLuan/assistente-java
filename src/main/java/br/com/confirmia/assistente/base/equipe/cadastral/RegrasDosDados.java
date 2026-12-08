package br.com.confirmia.assistente.base.equipe.cadastral;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.provisionamento.DocumentosFiscais;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/**
 * A leitura, a validação e o "completo" da ficha cadastral (spec D, D1, itens 6 e 7). Salvar <b>parcial</b> é permitido: campo vazio não é erro, campo preenchido errado é. O mesmo
 * conjunto de regras vale para o cliente e para a equipe. Nada daqui vai a log (CPF, CNPJ, telefone e endereço são dado pessoal).
 */
public final class RegrasDosDados {

	/** Os campos da ficha, na ordem da tabela. */
	public static final List<String> CAMPOS = List.of("tipo_pessoa", "nome_do_negocio", "nome_legal", "documento", "responsavel_nome", "responsavel_papel",
			"responsavel_telefone",
			"responsavel_email", "responsavel_cpf", "cep", "logradouro", "numero", "complemento", "bairro", "cidade", "uf", "codigo_ibge", "email_fiscal");

	/** Obrigatórios para estar completo (o CPF do responsável, o complemento e o código do IBGE são opcionais). */
	public static final List<String> OBRIGATORIOS = List.of("tipo_pessoa", "nome_do_negocio", "nome_legal", "documento", "responsavel_nome",
			"responsavel_papel",
			"responsavel_telefone", "responsavel_email", "cep", "logradouro", "numero", "bairro", "cidade", "uf", "email_fiscal");

	private static final Map<String, Integer> LIMITES = Map.ofEntries(Map.entry("nome_do_negocio", 120), Map.entry("nome_legal", 150),
			Map.entry("responsavel_nome", 120),
			Map.entry("responsavel_email", 254), Map.entry("email_fiscal", 254), Map.entry("logradouro", 150), Map.entry("numero", 20),
			Map.entry("complemento", 80),
			Map.entry("bairro", 80), Map.entry("cidade", 80));

	private static final Set<String> UFS = Set.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT", "MS", "MG", "PA", "PB", "PR", "PE", "PI",
			"RJ", "RN", "RS",
			"RO", "RR", "SC", "SP", "SE", "TO");
	private static final Set<String> PAPEIS = Set.of("dono", "socio", "gerente", "outro");
	private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+");
	private static final Pattern PONTUACAO = Pattern.compile("[.\\-/\\s]");
	private static final Pattern PONTUACAO_DO_TELEFONE = Pattern.compile("[\\s().\\-+]");
	private static final Pattern DOCUMENTO = Pattern.compile("[0-9A-Z]{11}|[0-9A-Z]{14}");

	private RegrasDosDados() {
	}

	/**
	 * Lê o corpo {@code {"campo": "texto" | null}}: só os campos presentes entram (ausente = não mexer), vazio vira {@code null} (limpa), tudo cortado nas pontas e normalizado (só
	 * dígitos no telefone, CEP e CPF; documento e UF em maiúsculas; e-mail em minúsculas). Campo desconhecido e tipo errado são 422.
	 */
	public static Map<String, @Nullable String> lerCorpo(JsonNode corpo, Erros erros, List<Object> loc) {
		var lidos = new LinkedHashMap<String, @Nullable String>();
		JsonNode obj = Pydantic.objeto(erros, loc, corpo);
		if (obj == null) {
			return lidos;
		}
		for (String campo : CAMPOS) {
			JsonNode no = obj.get(campo);
			if (no == null) {
				continue;
			}
			if (no.isNull()) {
				lidos.put(campo, null);
				continue;
			}
			var locDoCampo = Pydantic.loc(loc, campo);
			if (Pydantic.surrogateSolto(erros, locDoCampo, no)) {
				continue;
			}
			String texto = Pydantic.texto(erros, locDoCampo, no, true, null, 400, null);
			if (texto == null) {
				continue;
			}
			lidos.put(campo, texto.isEmpty() ? null : normalizar(campo, texto));
		}
		Pydantic.extraProibido(erros, loc, obj, Set.copyOf(CAMPOS));
		return lidos;
	}

	private static String normalizar(String campo, String texto) {
		return switch (campo) {
			case "documento", "responsavel_cpf" -> PONTUACAO.matcher(texto).replaceAll("").toUpperCase(Locale.ROOT);
			case "responsavel_telefone" -> PONTUACAO_DO_TELEFONE.matcher(texto).replaceAll("");
			case "cep" -> PONTUACAO.matcher(texto).replaceAll("");
			case "uf" -> texto.toUpperCase(Locale.ROOT);
			case "responsavel_email", "email_fiscal" -> texto.toLowerCase(Locale.ROOT);
			case "tipo_pessoa", "responsavel_papel" -> texto.toLowerCase(Locale.ROOT);
			default -> texto;
		};
	}

	/**
	 * Confere a ficha já mesclada: só os campos de {@code presentes} (os que o pedido trouxe) são validados um a um, e a coerência entre tipo de pessoa e documento quando um dos dois
	 * veio. Os erros vão para {@code erros}, com o campo em {@code loc}.
	 */
	public static void validar(Map<String, @Nullable String> ficha, Set<String> presentes, Erros erros, List<Object> loc) {
		for (String campo : presentes) {
			String valor = ficha.get(campo);
			if (valor == null) {
				continue;
			}
			String erro = erroDoCampo(campo, valor);
			if (erro != null) {
				erros.adicionar(Pydantic.loc(loc, campo), erro);
			}
		}
		if (presentes.contains("tipo_pessoa") || presentes.contains("documento")) {
			String tipo = ficha.get("tipo_pessoa");
			String documento = ficha.get("documento");
			boolean documentoOk = documento == null || (DOCUMENTO.matcher(documento).matches() && DocumentosFiscais.erro(documento) == null);
			if (tipo != null && documento != null && documentoOk
					&& (("fisica".equals(tipo) && documento.length() != 11) || ("juridica".equals(tipo) && documento.length() != 14))) {
				erros.adicionar(Pydantic.loc(loc, "documento"), "Value error, documento incoerente com o tipo de pessoa");
			}
		}
	}

	private static @Nullable String erroDoCampo(String campo, String valor) {
		Integer limite = LIMITES.get(campo);
		if (limite != null && valor.codePointCount(0, valor.length()) > limite) {
			return "String should have at most " + limite + " characters";
		}
		return switch (campo) {
			case "tipo_pessoa" -> "fisica".equals(valor) || "juridica".equals(valor) ? null : "Input should be 'fisica' or 'juridica'";
			case "responsavel_papel" -> PAPEIS.contains(valor) ? null : "Input should be 'dono', 'socio', 'gerente' or 'outro'";
			case "documento" -> !DOCUMENTO.matcher(valor).matches() ? (valor.length() <= 11 ? DocumentosFiscais.CPF_INVALIDO : DocumentosFiscais.CNPJ_INVALIDO)
					: DocumentosFiscais.erro(valor);
			case "responsavel_cpf" -> DocumentosFiscais.cpfValido(valor) ? null : DocumentosFiscais.CPF_INVALIDO;
			case "responsavel_telefone" -> valor.matches("[0-9]{10,11}") ? null : "Value error, telefone com DDD precisa ter 10 ou 11 dígitos";
			case "cep" -> valor.matches("[0-9]{8}") ? null : "Value error, CEP precisa ter 8 dígitos";
			case "uf" -> UFS.contains(valor) ? null : "Value error, UF inválida";
			case "codigo_ibge" -> valor.matches("[0-9]{7}") ? null : "Value error, código do IBGE inválido";
			case "responsavel_email", "email_fiscal" -> EMAIL.matcher(valor).matches() ? null : "Value error, e-mail inválido";
			default -> null;
		};
	}

	private static boolean documentoValido(String valor) {
		return DOCUMENTO.matcher(valor).matches() && DocumentosFiscais.erro(valor) == null;
	}

	/** Os obrigatórios que a ficha ainda não tem, na ordem. Vazio = completa. */
	public static List<String> faltando(Map<String, @Nullable String> ficha) {
		var falta = new ArrayList<String>();
		for (String campo : OBRIGATORIOS) {
			String valor = ficha.get(campo);
			// Spec X, lote 2 (DXL2.7): documento com dígito verificador inválido (dado antigo) conta como faltando
			if (valor == null || valor.isBlank() || ("documento".equals(campo) && !documentoValido(valor))) {
				falta.add(campo);
			}
		}
		return falta;
	}
}
