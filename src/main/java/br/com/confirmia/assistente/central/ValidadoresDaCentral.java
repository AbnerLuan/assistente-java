package br.com.confirmia.assistente.central;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.StringNode;

/**
 * Os validadores das escritas das specs 46, 47 e 48 do Python (central.py:1137-1311 e :1466-1555), com as mensagens exatas, inclusive o
 * {@code repr}. Não se unificam com os da pendência (_id_pendencia, _titulo): há testes que conferem os textos de cada um.
 */
final class ValidadoresDaCentral {

	static final List<String> ESCOPOS_CONTA = List.of("MES", "DAQUI_EM_DIANTE");
	static final int LIMITE_CONTA = 100;
	static final int LIMITE_DESCRICAO = 200;
	static final int LIMITE_LOJA = 80;
	static final int LIMITE_CATEGORIA_CONTA = 80;
	static final int LIMITE_NOME_CONTA = 100;
	static final int LIMITE_TEXTO_CURTO = 100;
	static final int LIMITE_OBSERVACAO = 1000;
	static final List<String> LIMPAR_LANC = List.of("obs", "formaPagamento");
	static final List<String> LIMPAR_PEND = List.of("observacao", "prazo", "lembrarEm");
	static final List<String> LIMPAR_MOV = List.of("obs", "taxas");
	static final List<String> TIPOS_MOVIMENTACAO = List.of("COMPRA", "VENDA", "PROVENTO", "APLICACAO", "RESGATE");
	static final List<String> TIPOS_DA_CONSULTA = List.of("COMPRA", "VENDA", "PROVENTO", "APLICACAO", "RESGATE", "APORTE", "RETIRADA",
			"EVENTO");
	static final List<String> SUBTIPOS_PROVENTO = List.of("DIVIDENDO", "JCP", "RENDIMENTO_FII", "JUROS_CUPOM", "REEMBOLSO",
			"ALUGUEL_ACOES");
	static final int LIMITE_ATIVO = 120;
	static final int LIMITE_SUBTIPO = 40;
	static final int LIMITE_MOVIMENTACOES = 50;
	static final Map<String, Integer> CASAS_DA_GRANDEZA = Map.of("quantidade", 8, "precoUnitario", 6, "valor", 2, "taxas", 2);
	private static final Map<String, String> ROTULO_DA_GRANDEZA = Map.of("quantidade", "quantidade", "precoUnitario", "preço unitário",
			"valor", "valor", "taxas", "taxas");

	private static final Pattern MILHAR_BR = Pattern.compile("[1-9][0-9]{0,2}(\\.[0-9]{3})+");
	private static final Pattern ZERO = Pattern.compile("0+([.,]0+)?");
	private static final Pattern CODIGO_DE_ATIVO = Pattern.compile("[A-Za-z0-9]{1,12}");
	private static final BigInteger MAIOR_ID = BigInteger.valueOf(Long.MAX_VALUE);
	private static final DateTimeFormatter DIA_MES_ANO = DateTimeFormatter.ofPattern("dd/MM/uuuu");

	private ValidadoresDaCentral() {
	}

	static String maiusculas(String texto) {
		return texto.toUpperCase(Locale.ROOT);
	}

	private static boolean controle(int c) {
		return Character.getType(c) == Character.CONTROL;
	}

	static boolean informado(JsonNode valor) {
		return valor != null && !valor.isNull() && !(valor.isString() && PythonTexto.strip(valor.asString()).isEmpty());
	}

	static String conta(JsonNode valor) {
		String texto = valor != null && valor.isString() ? PythonTexto.strip(valor.asString()) : "";
		if (texto.isEmpty()) {
			throw new ErroCentral("Informe a conta fixa pelo nome (ex.: 'luz'); se não souber o nome, consulte central_contas.");
		}
		if (PythonTexto.linhas(texto).size() > 1 || texto.codePoints().anyMatch(ValidadoresDaCentral::controle)) {
			throw new ErroCentral("Conta inválida: mande o nome numa linha só, sem caractere de controle.");
		}
		if (PythonTexto.temSurrogateSolto(texto)) {
			throw new ErroCentral("Conta inválida: o nome tem um caractere inválido; mande só o texto.");
		}
		if (texto.length() > LIMITE_CONTA) {
			throw new ErroCentral("Conta inválida: o nome pode ter até " + LIMITE_CONTA + " caracteres (emojis contam como dois).");
		}
		return texto;
	}

	static String escopo(JsonNode valor) {
		String texto = valor != null && valor.isString() ? maiusculas(PythonTexto.strip(valor.asString())) : "";
		if (!ESCOPOS_CONTA.contains(texto)) {
			throw new ErroCentral("Escopo inválido (" + PyValor.repr(valor) + "): use MES ou DAQUI_EM_DIANTE (ou omita).");
		}
		return texto;
	}

	static String valorDaConta(JsonNode valor, String quem) {
		if (valor != null && valor.isString()) {
			String texto = ValoresDaCentral.semEspacos(valor.asString().replace("R$", ""));
			if (MILHAR_BR.matcher(texto).matches()) {
				valor = StringNode.valueOf(texto.replace(".", ""));
			}
			else if (texto.indexOf(',') < 0 && texto.chars().filter(c -> c == '.').count() > 1) {
				// "12.34.56": o separar leria 123456; aqui é recusado antes de ir à Central
				throw new ErroCentral("Valor ambíguo: " + PyValor.repr(valor)
						+ " pode ter separador de milhar ou decimal. Mande como número (1500 ou 1.5) "
						+ "ou com duas casas e sem separador de milhar ('1500.00').");
			}
		}
		try {
			return ValoresDaCentral.canonico(ValoresDaCentral.decimal(valor));
		}
		catch (ErroCentral erro) {
			if (erro.getMessage().contains("deve ser positivo")) {
				// A mensagem do decimal fala em tipo DESPESA/RECEITA, que as contas não têm
				throw new ErroCentral("Valor " + PyValor.repr(valor) + " inválido: o valor " + quem + " deve ser maior que zero.");
			}
			throw erro;
		}
	}

	/** O {@code _inteiro} do Python numa variante {@code long} (a atual devolve int): o id vai de 1 a 2^63-1. */
	private static BigInteger inteiroDoId(JsonNode valor) {
		if (valor == null || valor.isBoolean()) {
			return null;
		}
		if (valor.isIntegralNumber()) {
			return valor.bigIntegerValue();
		}
		if (valor.isNumber()) {
			double real = valor.doubleValue();
			if (!Double.isNaN(real) && !Double.isInfinite(real) && real == Math.rint(real)) {
				return new BigDecimal(real).toBigInteger();
			}
			return null;
		}
		if (valor.isString()) {
			String aparado = PythonTexto.strip(valor.asString());
			if (!aparado.isEmpty() && aparado.chars().allMatch(c -> c >= '0' && c <= '9')) {
				return new BigInteger(aparado);
			}
		}
		return null;
	}

	static long idDoItem(JsonNode valor, String oQue, String consulta) {
		BigInteger numero = inteiroDoId(valor);
		if (numero == null || numero.signum() < 1 || numero.compareTo(MAIOR_ID) > 0) {
			throw new ErroCentral("Id " + oQue + " inválido (" + PyValor.repr(valor)
					+ "): use o número inteiro positivo que aparece na consulta (" + consulta + ").");
		}
		return numero.longValueExact();
	}

	static String textoLivre(String nome, JsonNode valor, int limite, boolean variasLinhas) {
		if (valor == null || !valor.isString()) {
			throw new ErroCentral(nome + " inválido: mande um texto.");
		}
		String texto = PythonTexto.strip(valor.asString());
		if (!variasLinhas && PythonTexto.linhas(texto).size() > 1) {
			throw new ErroCentral(nome + " inválido: mande numa linha só, sem quebra de linha.");
		}
		if (texto.codePoints().anyMatch(c -> controle(c) && !(variasLinhas && (c == '\n' || c == '\r' || c == '\t')))) {
			throw new ErroCentral(nome + " inválido: tem caractere de controle; mande só o texto.");
		}
		if (PythonTexto.temSurrogateSolto(texto)) {
			throw new ErroCentral(nome + " inválido: tem um caractere inválido; mande só o texto.");
		}
		if (texto.length() > limite) {
			throw new ErroCentral(nome + " inválido: no máximo " + limite + " caracteres (emojis contam como dois).");
		}
		return texto;
	}

	static boolean booleano(String nome, JsonNode valor) {
		if (valor == null || !valor.isBoolean()) {
			throw new ErroCentral(nome + " inválido (" + PyValor.repr(valor) + "): use verdadeiro ou falso.");
		}
		return valor.booleanValue();
	}

	static void camposAceitos(Map<String, JsonNode> campos, Set<String> aceitos) {
		var desconhecidos = new TreeSet<>(PyValor.POR_PONTO_DE_CODIGO);
		for (String nome : campos.keySet()) {
			if (!aceitos.contains(nome)) {
				desconhecidos.add(nome);
			}
		}
		if (!desconhecidos.isEmpty()) {
			throw new ErroCentral("Campos que a Central não aceita aqui: " + String.join(", ", desconhecidos) + ".");
		}
	}

	static List<String> limpar(JsonNode valor, List<String> permitidos, Map<String, JsonNode> campos) {
		var nomes = new ArrayList<String>();
		if (valor == null || valor.isNull()) {
			return nomes;
		}
		var itens = new ArrayList<JsonNode>();
		if (valor.isString()) {
			itens.add(valor);
		}
		else if (valor.isArray()) {
			valor.forEach(itens::add);
		}
		if ((!valor.isString() && !valor.isArray()) || itens.stream().anyMatch(i -> !i.isString())) {
			throw new ErroCentral("limpar inválido: mande uma lista com " + String.join(", ", permitidos) + ".");
		}
		for (JsonNode item : itens) {
			String nome = PythonTexto.strip(item.asString());
			if (nome.isEmpty()) {
				continue;
			}
			if (!permitidos.contains(nome)) {
				throw new ErroCentral("Não dá para limpar " + PythonTexto.repr(nome) + ": só " + String.join(", ", permitidos) + ".");
			}
			if (informado(campos.get(nome))) {
				throw new ErroCentral(nome + " está em limpar e também com valor: escolha um dos dois.");
			}
			if (!nomes.contains(nome)) {
				nomes.add(nome);
			}
		}
		return nomes;
	}

	static String tipoDaMovimentacao(JsonNode valor, List<String> permitidos) {
		String texto = valor != null && valor.isString() ? maiusculas(PythonTexto.strip(valor.asString())) : "";
		if (!permitidos.contains(texto)) {
			throw new ErroCentral("Tipo inválido (" + PyValor.repr(valor) + "): use " + String.join(", ", permitidos) + ".");
		}
		return texto;
	}

	static String ativo(JsonNode valor) {
		if (!informado(valor)) {
			throw new ErroCentral("Informe o ativo pelo código ou nome (ex.: 'BBAS3'); se não souber, consulte central_catalogo.");
		}
		String texto = textoLivre("Ativo", valor, LIMITE_ATIVO, false);
		// Código ("bbas3") sobe em maiúsculas: a mesma compra escrita de outro jeito tem o mesmo corpo e a mesma chave
		return CODIGO_DE_ATIVO.matcher(texto).matches() ? maiusculas(texto) : texto;
	}

	static String sinal(JsonNode valor) {
		if (valor != null && valor.isBoolean()) {
			return null;
		}
		if (valor != null && valor.isIntegralNumber()) {
			int s = valor.bigIntegerValue().signum();
			return s == 0 ? "zero" : s < 0 ? "negativo" : null;
		}
		if (valor != null && valor.isNumber()) {
			double real = valor.doubleValue();
			return real == 0 ? "zero" : real < 0 ? "negativo" : null;
		}
		String texto = ValoresDaCentral.semEspacos(PyValor.str(valor).replace("R$", ""));
		if (texto.startsWith("-")) {
			return "negativo";
		}
		return ZERO.matcher(texto).matches() ? "zero" : null;
	}

	private static String capitalizar(String texto) {
		return texto.isEmpty() ? texto : texto.substring(0, 1).toUpperCase(Locale.ROOT) + texto.substring(1).toLowerCase(Locale.ROOT);
	}

	static String grandeza(String nome, JsonNode valor, boolean reais) {
		String rotulo = ROTULO_DA_GRANDEZA.get(nome);
		String sinal = sinal(valor);
		if ("zero".equals(sinal) && nome.equals("taxas")) {
			throw new ErroCentral("Taxas " + PyValor.repr(valor) + " inválidas: sem taxa: omita o campo (ou use limpar na edição).");
		}
		if (sinal != null) {
			throw new ErroCentral(capitalizar(rotulo) + " " + PyValor.repr(valor) + " inválido: não pode ser " + sinal
					+ "; mande um número maior que zero.");
		}
		String texto = reais ? valorDaConta(valor, "de " + rotulo) : ValoresDaCentral.canonico(ValoresDaCentral.decimal(valor));
		int ponto = texto.indexOf('.');
		int casas = ponto < 0 ? 0 : texto.length() - ponto - 1;
		if (casas > CASAS_DA_GRANDEZA.get(nome)) {
			throw new ErroCentral(capitalizar(rotulo) + " " + PyValor.repr(valor) + " inválido: no máximo " + CASAS_DA_GRANDEZA.get(nome)
					+ " casas decimais.");
		}
		return texto;
	}

	static String dataNaoFutura(JsonNode valor, LocalDate hoje) {
		String texto = ValoresDaCentral.dataIso(valor);
		if (texto.compareTo(hoje.toString()) > 0) {
			throw new ErroCentral("Data " + PyValor.repr(valor) + " no futuro: a Central não aceita data depois de hoje ("
					+ DIA_MES_ANO.format(hoje) + ").");
		}
		return texto;
	}

	/** Sempre preenchida (hoje no fuso de Brasília, congelado no turno): a retentativa usa a mesma chave. */
	static String dataOuHoje(JsonNode valor, LocalDate hoje) {
		return informado(valor) ? dataNaoFutura(valor, hoje) : hoje.toString();
	}

	static String subtipo(JsonNode valor) {
		String texto = maiusculas(textoLivre("Subtipo", valor, LIMITE_SUBTIPO, false));
		if (!SUBTIPOS_PROVENTO.contains(texto)) {
			throw new ErroCentral("Subtipo inválido (" + PyValor.repr(valor) + "): use " + String.join(", ", SUBTIPOS_PROVENTO) + ".");
		}
		return texto;
	}
}
