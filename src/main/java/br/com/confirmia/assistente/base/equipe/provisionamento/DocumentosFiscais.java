package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * CPF e CNPJ do formulário de ativação (spec U, U2, D7): confere o tamanho, os caracteres e os dígitos verificadores, e recusa a sequência repetida. O CNPJ é o alfanumérico da IN RFB
 * 2.229/2024 (12 caracteres {@code [0-9A-Z]} e 2 dígitos verificadores): cada caractere vale o código ASCII menos 48, com os pesos de 2 a 9 do módulo 11 (o CNPJ só de números é o mesmo
 * cálculo). Recebe o documento já sem pontuação e em maiúsculas.
 */
public final class DocumentosFiscais {

	public static final String CPF_INVALIDO = "Value error, CPF inválido";
	public static final String CNPJ_INVALIDO = "Value error, CNPJ inválido";

	private static final Pattern CPF = Pattern.compile("[0-9]{11}");
	private static final Pattern CNPJ = Pattern.compile("[0-9A-Z]{12}[0-9]{2}");

	private DocumentosFiscais() {
	}

	/** A mensagem do erro, ou nulo se o documento vale: até 11 caracteres é CPF, acima é CNPJ. */
	public static @Nullable String erro(String documento) {
		if (documento.length() <= 11) {
			return cpfValido(documento) ? null : CPF_INVALIDO;
		}
		return cnpjValido(documento) ? null : CNPJ_INVALIDO;
	}

	public static boolean cpfValido(String cpf) {
		if (!CPF.matcher(cpf).matches() || repetido(cpf)) {
			return false;
		}
		int primeiro = digitoDoCpf(cpf, 9);
		int segundo = digitoDoCpf(cpf, 10);
		return valor(cpf.charAt(9)) == primeiro && valor(cpf.charAt(10)) == segundo;
	}

	public static boolean cnpjValido(String cnpj) {
		if (!CNPJ.matcher(cnpj).matches() || repetido(cnpj)) {
			return false;
		}
		int primeiro = digitoDoCnpj(cnpj, 12);
		int segundo = digitoDoCnpj(cnpj, 13);
		return valor(cnpj.charAt(12)) == primeiro && valor(cnpj.charAt(13)) == segundo;
	}

	/** O dígito verificador do CPF sobre os {@code n} primeiros dígitos: pesos de {@code n + 1} até 2. */
	private static int digitoDoCpf(String cpf, int n) {
		int soma = 0;
		for (int i = 0; i < n; i++) {
			soma += valor(cpf.charAt(i)) * (n + 1 - i);
		}
		int resto = soma % 11;
		return resto < 2 ? 0 : 11 - resto;
	}

	/** O dígito verificador do CNPJ sobre os {@code n} primeiros caracteres: pesos 2 a 9, da direita para a esquerda, repetindo. */
	private static int digitoDoCnpj(String cnpj, int n) {
		int soma = 0;
		int peso = 2;
		for (int i = n - 1; i >= 0; i--) {
			soma += valor(cnpj.charAt(i)) * peso;
			peso = peso == 9 ? 2 : peso + 1;
		}
		int resto = soma % 11;
		return resto < 2 ? 0 : 11 - resto;
	}

	/** O valor do caractere no cálculo: o código ASCII menos 48 (0 a 9 valem eles mesmos; A vale 17). */
	private static int valor(char c) {
		return c - '0';
	}

	private static boolean repetido(String texto) {
		return texto.chars().distinct().count() == 1;
	}
}
