package br.com.confirmia.assistente.central;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.tempo.FromIsoFormat;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;

/**
 * As pendências (to-do) da Central, RN-104 (central.py:879-1079): criar, listar, concluir e reabrir, com a validação local antes
 * de qualquer pedido, e a revisão de um mês fechado ({@code central_revisao}, :853-875).
 */
final class PendenciasDaCentral {

	private static final int LIMITE_TITULO = 200;
	private static final int LIMITE_OBSERVACAO = 1000;
	private static final String LEMBRETE_NO_PASSADO = "O lembrete precisa ser para agora ou depois. (código: RN-103)";
	private static final long ANTECEDENCIA_LEMBRETE_MICROS = 60L * 1_000_000L;
	private static final long LIMITE_DO_FUSO_MICROS = 18L * 3600 * 1_000_000;
	private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
	private static final DateTimeFormatter SEGUNDOS_COM_FUSO = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssxxx");
	private static final Pattern DATA_HORA = Pattern
			.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}[T ][0-9]{2}:[0-9]{2}(:[0-9]{2}(\\.[0-9]{1,6})?)?(Z|[+-][0-9]{2}:[0-9]{2})?");
	private static final BigInteger MAIOR_ID = BigInteger.valueOf(Long.MAX_VALUE);

	private final GravacaoNaCentral gravacao;
	private final ConsultasDaCentral consultas;
	private final ClienteDaCentral cliente;
	private final Clock relogio;

	PendenciasDaCentral(GravacaoNaCentral gravacao, ConsultasDaCentral consultas, ClienteDaCentral cliente, Clock relogio) {
		this.gravacao = gravacao;
		this.consultas = consultas;
		this.cliente = cliente;
		this.relogio = relogio;
	}

	// --- validação local ---

	private static boolean temControle(String texto) {
		return texto.codePoints().anyMatch(c -> Character.getType(c) == Character.CONTROL);
	}

	static String titulo(JsonNode valor) {
		if (valor == null || !valor.isString() || PythonTexto.strip(valor.asString()).isEmpty()) {
			throw new ErroCentral("Informe o título da pendência. (código: RN-101)");
		}
		String texto = PythonTexto.strip(valor.asString());
		if (PythonTexto.linhas(texto).size() > 1) {
			throw new ErroCentral("Título da pendência inválido: mande numa linha só, sem quebra de linha.");
		}
		if (temControle(texto)) {
			throw new ErroCentral("Título da pendência inválido: tem caractere de controle; mande só o texto.");
		}
		if (PythonTexto.temSurrogateSolto(texto)) {
			throw new ErroCentral("Título da pendência inválido: o título tem um caractere inválido; mande só o texto.");
		}
		// A Central conta o tamanho como o Java (String.length): um emoji vale dois
		if (texto.length() > LIMITE_TITULO) {
			throw new ErroCentral("O título da pendência pode ter até " + LIMITE_TITULO
					+ " caracteres (emojis contam como dois). (código: RN-101)");
		}
		return texto;
	}

	static String observacao(JsonNode valor) {
		if (valor == null || valor.isNull()) {
			return null;
		}
		if (!valor.isString()) {
			throw new ErroCentral("Observação inválida: mande um texto.");
		}
		String texto = PythonTexto.strip(valor.asString());
		if (PythonTexto.temSurrogateSolto(texto)) {
			throw new ErroCentral("Observação inválida: a observação tem um caractere inválido; mande só o texto.");
		}
		if (texto.length() > LIMITE_OBSERVACAO) {
			throw new ErroCentral("Observação inválida: no máximo " + LIMITE_OBSERVACAO + " caracteres (emojis contam como dois).");
		}
		return texto.isEmpty() ? null : texto;
	}

	static String prioridade(JsonNode valor) {
		String texto = valor != null && valor.isString() ? PythonTexto.strip(valor.asString()).toUpperCase(java.util.Locale.ROOT) : "";
		if (!texto.equals("NORMAL") && !texto.equals("ALTA")) {
			throw new ErroCentral("Prioridade inválida (" + PyValor.repr(valor) + "): use NORMAL ou ALTA.");
		}
		return texto;
	}

	static String statusDaPendencia(JsonNode valor) {
		String texto = valor != null && valor.isString()
				? PythonTexto.strip(valor.asString()).toUpperCase(java.util.Locale.ROOT).replace(" ", "_") : "";
		return switch (texto) {
			case "A_FAZER" -> "A_FAZER";
			case "FEITO" -> "FEITO";
			case "TODAS" -> "todas";
			default -> throw new ErroCentral("Status inválido (" + PyValor.repr(valor) + "): use A_FAZER, FEITO ou todas.");
		};
	}

	private static ErroCentral horarioInvalido(JsonNode valor) {
		return new ErroCentral("Horário do lembrete inválido (" + PyValor.repr(valor)
				+ "): use AAAA-MM-DDTHH:MM, no horário de Brasília (ex.: 2026-10-22T08:00), ou com o fuso (2026-10-22T08:00:00-03:00).");
	}

	/** Data e hora com fuso, como a Central pede: com fuso, sai como veio (só o separador vira T); sem fuso, vale São Paulo. */
	String lembrarEm(JsonNode valor) {
		String texto = valor != null && valor.isString() ? PythonTexto.strip(valor.asString()) : "";
		FromIsoFormat.Momento momento;
		if (!DATA_HORA.matcher(texto).matches()) {
			throw horarioInvalido(valor);
		}
		try {
			momento = FromIsoFormat.ler(texto);
		}
		catch (IllegalArgumentException ilegivel) {
			throw horarioInvalido(valor);
		}
		// A Central (Java, ZoneOffset) só aceita fuso entre -18:00 e +18:00
		if (momento.comFuso() && Math.abs(momento.deslocamentoEmMicros()) > LIMITE_DO_FUSO_MICROS) {
			throw horarioInvalido(valor);
		}
		long instanteEmMicros;
		if (momento.comFuso()) {
			instanteEmMicros = momento.local().toEpochSecond(ZoneOffset.UTC) * 1_000_000L + momento.micro()
					- momento.deslocamentoEmMicros();
		}
		else {
			instanteEmMicros = momento.local().atZone(FUSO).toEpochSecond() * 1_000_000L + momento.micro();
		}
		var agora = relogio.instant();
		long limite = agora.getEpochSecond() * 1_000_000L + agora.getNano() / 1000 + ANTECEDENCIA_LEMBRETE_MICROS;
		if (instanteEmMicros < limite) {
			throw new ErroCentral(LEMBRETE_NO_PASSADO);
		}
		if (momento.comFuso()) {
			// A Central lê ISO 8601, que pede o T entre a data e a hora
			return texto.substring(0, 10) + "T" + texto.substring(11);
		}
		LocalDateTime local = momento.local();
		return local.atZone(FUSO).format(SEGUNDOS_COM_FUSO);
	}

	static long idDaPendencia(JsonNode valor) {
		BigInteger numero = null;
		if (valor != null && !valor.isBoolean()) {
			if (valor.isIntegralNumber()) {
				numero = valor.bigIntegerValue();
			}
			else if (valor.isNumber()) {
				double real = valor.doubleValue();
				if (!Double.isNaN(real) && !Double.isInfinite(real) && real == Math.rint(real)) {
					numero = new java.math.BigDecimal(real).toBigInteger();
				}
			}
			else if (valor.isString()) {
				String aparado = PythonTexto.strip(valor.asString());
				if (!aparado.isEmpty() && aparado.chars().allMatch(c -> c >= '0' && c <= '9')) {
					numero = new BigInteger(aparado);
				}
			}
		}
		if (numero == null || numero.signum() < 1 || numero.compareTo(MAIOR_ID) > 0) {
			throw new ErroCentral("Id da pendência inválido (" + PyValor.repr(valor)
					+ "): use o número inteiro positivo que aparece na listagem (central_pendencias).");
		}
		return numero.longValueExact();
	}

	private static boolean informado(JsonNode valor) {
		return valor != null && !valor.isNull() && !(valor.isString() && PythonTexto.strip(valor.asString()).isEmpty());
	}

	// --- as ferramentas ---

	private static String resultado(GravacaoNaCentral.Gravado gravado, String feito) {
		String descricao = gravado.descricao().isEmpty() ? "pendência anterior desta mesma mensagem" : gravado.descricao();
		if (gravado.reutilizada()) {
			return "Já estava feito na Central (esta mensagem já tinha sido processada): " + descricao + ". Chave: " + gravado.chave()
					+ ". Não repita.";
		}
		String inicio = gravado.replay() ? "Já estava feito na Central (repetição desta mesma mensagem)" : feito;
		String id = gravado.id() != null ? " Id da pendência: " + gravado.id() + "." : "";
		return inicio + ": " + (gravado.descricao().isEmpty() ? "pendência" : gravado.descricao()) + "." + id
				+ " Chave (para central_desfazer): " + gravado.chave();
	}

	String criar(Map<String, JsonNode> args) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("titulo", titulo(args.get("titulo")));
		String observacao = observacao(args.get("observacao"));
		if (observacao != null) {
			corpo.put("observacao", observacao);
		}
		if (informado(args.get("prazo"))) {
			corpo.put("prazo", ValoresDaCentral.dataIso(args.get("prazo")));
		}
		if (informado(args.get("prioridade"))) {
			corpo.put("prioridade", prioridade(args.get("prioridade")));
		}
		if (informado(args.get("lembrar_em"))) {
			corpo.put("lembrarEm", lembrarEm(args.get("lembrar_em")));
		}
		return resultado(gravacao.gravar("/pendencias", "/pendencias", corpo), "Criada na Central");
	}

	String listar(Map<String, JsonNode> args) {
		var params = new LinkedHashMap<String, String>();
		if (informado(args.get("status"))) {
			params.put("status", statusDaPendencia(args.get("status")));
		}
		if (informado(args.get("ate"))) {
			params.put("ate", ValoresDaCentral.dataIso(args.get("ate")));
		}
		var corpo = consultas.consultar("/pendencias", params.isEmpty() ? null : params);
		String texto = PyValor.texto(corpo.get("texto"));
		if (texto.isEmpty()) {
			texto = "A Central não devolveu o texto da lista.";
		}
		List<String> linhas = ConsultasDaCentral.linhasDasPendencias(corpo.get("itens"));
		if (linhas.isEmpty()) {
			return texto;
		}
		return texto + "\n\nItens (o id serve para concluir, reabrir ou editar: central_pendencia_editar):\n" + String.join("\n", linhas);
	}

	String mudar(JsonNode idDoModelo, String acao) {
		long id = idDaPendencia(idDoModelo);
		var gravado = gravacao.gravar("/pendencias/" + id + "/" + acao, "/pendencias/{id}/" + acao, null);
		return resultado(gravado, "Feito na Central");
	}

	private static String mesAnterior(java.time.LocalDate hoje) {
		int ano = hoje.getMonthValue() == 1 ? hoje.getYear() - 1 : hoje.getYear();
		int mes = hoje.getMonthValue() == 1 ? 12 : hoje.getMonthValue() - 1;
		return String.format("%04d-%02d", ano, mes);
	}

	String revisao(JsonNode competenciaDoModelo) {
		JsonNode competencia = competenciaDoModelo;
		if (competencia == null || competencia.isNull() || (competencia.isString() && PythonTexto.strip(competencia.asString()).isEmpty())) {
			competencia = tools.jackson.databind.node.StringNode.valueOf(mesAnterior(java.time.LocalDate.now(relogio)));
		}
		String c = ValoresDaCentral.competencia(competencia);
		var resposta = cliente.chamar("GET", "/revisoes/" + c, "/revisoes/{competencia}", null, null, null, null, false);
		if (resposta.status() == 404) {
			if ("revisao_inexistente".equals(resposta.mapa().get("erro"))) {
				return "A revisão de " + c.substring(5) + "/" + c.substring(0, 4)
						+ " ainda não existe: ela é gerada quando o mês é fechado no Fluxo da Central.";
			}
			return "Essa consulta ainda não está disponível na Central.";
		}
		if (resposta.status() >= 400) {
			throw new ErroCentral(TextoDoErro.de(resposta.mapa(), resposta.status()));
		}
		String texto = PyValor.texto(resposta.mapa().get("texto"));
		return texto.isEmpty() ? "A Central não devolveu o texto dessa revisão." : texto;
	}
}
