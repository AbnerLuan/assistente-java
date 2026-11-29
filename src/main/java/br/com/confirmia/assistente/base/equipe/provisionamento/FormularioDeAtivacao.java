package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.whatsapp.Telefones;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O formulário de ativação do cliente (spec C, C3, D9): uma linha por cliente em {@code formulario_de_ativacao}, com as respostas num jsonb, a versão do formulário e o momento do
 * envio. Tudo roda no cliente do contexto (o RLS devolve só o próprio formulário); quem chama liga o cliente. O rascunho muda a cada passo; depois de enviado só a equipe muda (nenhuma
 * rota do cliente o altera). Os campos são os da versão 2: o que a equipe precisa para decidir e para montar o modelo do nicho.
 */
@Component
public class FormularioDeAtivacao {

	/** A versão dos campos abaixo: sobe quando um campo muda de sentido (2: sem o passo de serviços). */
	public static final int VERSAO = 2;

	/** Os documentos que se aceitam no envio do formulário (D8). */
	public static final List<String> DOCUMENTOS_DO_ENVIO = List.of("contrato-de-servico", "tratamento-de-dados", "termo-do-teste", "termo-de-risco-da-conexao");

	/** As faixas de conversas novas por dia; abaixo do critério de entrada (~10 por dia) só avisa a equipe (D9, D10), nunca bloqueia. */
	public static final List<String> FAIXAS = List.of("menos_de_10", "10_a_30", "31_a_100", "mais_de_100");
	public static final String FAIXA_ABAIXO_DO_CRITERIO = "menos_de_10";

	public static final String NOME_DA_CLINICA = "nome_da_clinica";
	public static final String RAZAO_SOCIAL = "razao_social";
	public static final String DOCUMENTO = "documento";
	public static final String CIDADE = "cidade";
	public static final String NICHO = "nicho";
	public static final String WHATSAPP = "whatsapp";
	public static final String HORARIO = "horario_de_atendimento";
	public static final String CONVERSAS_POR_DIA = "conversas_por_dia";
	public static final String SERVICOS_E_PRECOS = "servicos_e_precos";
	public static final String PERGUNTAS_FREQUENTES = "perguntas_frequentes";
	public static final String COMO_CONHECEU = "como_conheceu";

	/** Um campo do formulário: o nome da resposta, o tamanho máximo (em caracteres) e se o envio exige. */
	public record Campo(String nome, int maximo, boolean obrigatorio) {
	}

	/**
	 * Os campos, na ordem em que a tela os mostra. Na versão 2 (spec I, I4) o passo de serviços saiu: {@code servicos_e_precos} e {@code perguntas_frequentes} não são exigidos e a
	 * tela não os envia mais; continuam aceitos e legíveis para as respostas já enviadas na versão 1 (a ficha da equipe e a base do cliente).
	 */
	public static final List<Campo> CAMPOS = List.of(new Campo(NOME_DA_CLINICA, 120, true), new Campo(RAZAO_SOCIAL, 150, true), new Campo(DOCUMENTO, 30, true),
			new Campo(CIDADE, 80, true), new Campo(NICHO, 30, true), new Campo(WHATSAPP, 30, true), new Campo(HORARIO, 300, true),
			new Campo(CONVERSAS_POR_DIA, 20, true), new Campo(SERVICOS_E_PRECOS, 4000, false),
			new Campo(PERGUNTAS_FREQUENTES, 4000, false), new Campo(COMO_CONHECEU, 200, false));

	/** O estado do formulário do cliente: nenhum (nunca salvo), rascunho ou enviado. */
	public enum Estado {
		NENHUM, RASCUNHO, ENVIADO;

		public String valor() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** O que está guardado: as respostas na ordem dos campos, a versão, o envio e a última mudança (texto do banco). */
	public record Formulario(Map<String, String> respostas, int versao, @Nullable String enviadoEm, @Nullable String atualizadoEm) {

		public Estado estado() {
			return atualizadoEm == null ? Estado.NENHUM : enviadoEm == null ? Estado.RASCUNHO : Estado.ENVIADO;
		}
	}

	private static final String CLIENTE_PENDENTE = "EXISTS (SELECT 1 FROM cliente WHERE situacao = 'pendente')";
	private static final Pattern SO_ASCII = Pattern.compile("\\p{ASCII}*");
	private static final Pattern DOCUMENTO_VALIDO = Pattern.compile("[0-9A-Z]{11}|[0-9A-Z]{14}");
	private static final Pattern PONTUACAO_DO_DOCUMENTO = Pattern.compile("[.\\-/\\s]");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final PropriedadesDaConta propriedades;

	FormularioDeAtivacao(JdbcClient jdbc, Clock relogio, PropriedadesDaConta propriedades) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.propriedades = propriedades;
	}

	/** O formulário do cliente do contexto; sem linha, um formulário vazio ({@link Estado#NENHUM}). */
	public Formulario ler() {
		return linha().orElse(new Formulario(Map.of(), VERSAO, null, null));
	}

	public Estado estado() {
		return ler().estado();
	}

	/**
	 * Lê as respostas de um corpo {@code {"campo": "texto"}}: cada campo é texto (ou nulo, que o apaga), cortado nas pontas, dentro do tamanho e do formato dele; campo desconhecido é
	 * recusado. As respostas vazias saem do mapa. Os erros vão para {@code erros}, no {@code loc} dado.
	 */
	public Map<String, String> lerCorpo(JsonNode corpo, Erros erros, List<Object> loc) {
		var respostas = new LinkedHashMap<String, String>();
		JsonNode obj = Pydantic.objeto(erros, loc, corpo);
		if (obj == null) {
			return respostas;
		}
		for (Campo campo : CAMPOS) {
			JsonNode no = obj.get(campo.nome());
			if (no == null || no.isNull()) {
				continue;
			}
			var locDoCampo = Pydantic.loc(loc, campo.nome());
			if (Pydantic.surrogateSolto(erros, locDoCampo, no)) {
				continue;
			}
			String texto = Pydantic.texto(erros, locDoCampo, no, true, null, campo.maximo(), null);
			if (texto == null || texto.isEmpty()) {
				continue;
			}
			String normalizado = normalizar(campo.nome(), texto, erros, locDoCampo);
			if (normalizado != null) {
				respostas.put(campo.nome(), normalizado);
			}
		}
		Pydantic.extraProibido(erros, loc, obj, CAMPOS.stream().map(Campo::nome).collect(java.util.stream.Collectors.toSet()));
		return respostas;
	}

	private @Nullable String normalizar(String campo, String texto, Erros erros, List<Object> loc) {
		return switch (campo) {
			case DOCUMENTO -> documento(documentoEmMaiusculas(texto), erros, loc);
			case WHATSAPP -> celular(texto, erros, loc);
			case CONVERSAS_POR_DIA -> umDe(texto, FAIXAS, erros, loc);
			case NICHO -> umDe(texto, propriedades.nichos(), erros, loc);
			default -> texto;
		};
	}

	/**
	 * Sem pontuação e em maiúsculas, mas só se for ASCII: {@code toUpperCase} leva "ı" e "ſ" (que não são ASCII) para "I" e "S", e um documento não pode virar outro por isso. Fora de
	 * ASCII, devolve o texto como veio, que o padrão recusa.
	 */
	private static String documentoEmMaiusculas(String texto) {
		String limpo = PONTUACAO_DO_DOCUMENTO.matcher(texto).replaceAll("");
		return SO_ASCII.matcher(limpo).matches() ? limpo.toUpperCase(Locale.ROOT) : limpo;
	}

	/** O CPF ou CNPJ sem pontuação; com dígito verificador errado, sequência repetida ou tamanho fora de 11 e 14, registra "CPF inválido" ou "CNPJ inválido". */
	private static @Nullable String documento(String documento, Erros erros, List<Object> loc) {
		if (!DOCUMENTO_VALIDO.matcher(documento).matches()) {
			erros.adicionar(loc, documento.length() <= 11 ? DocumentosFiscais.CPF_INVALIDO : DocumentosFiscais.CNPJ_INVALIDO);
			return null;
		}
		String erro = DocumentosFiscais.erro(documento);
		if (erro != null) {
			erros.adicionar(loc, erro);
			return null;
		}
		return documento;
	}

	/** O celular gravado como a conexão o usa: {@code 55} + DDD + número (13 dígitos). */
	private static @Nullable String celular(String texto, Erros erros, List<Object> loc) {
		String celular = Telefones.celular(texto);
		if (celular == null) {
			erros.adicionar(loc, "Value error, informe o celular com DDD e o 9, como (11) 91234-5678");
		}
		return celular;
	}

	/** O texto se é um dos valores permitidos (a mensagem do {@code Literal} de sempre); senão registra o erro e devolve nulo. */
	private static @Nullable String umDe(String texto, List<String> permitidos, Erros erros, List<Object> loc) {
		return Pydantic.literal(erros, loc, JSON.getNodeFactory().stringNode(texto), permitidos);
	}

	/**
	 * Guarda o rascunho (as respostas novas substituem as de antes). {@code 409 formulario_enviado} se o formulário já foi enviado: depois do envio só a equipe muda. Cria a linha na
	 * primeira vez.
	 */
	public Formulario salvar(Map<String, String> respostas) {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		// A situação pendente vai na própria instrução (nada de conferir antes e gravar depois)
		int gravadas = jdbc.sql("INSERT INTO formulario_de_ativacao (respostas, versao_do_formulario, criado_em, atualizado_em) "
				+ "SELECT ?::jsonb, ?::int, ?::timestamptz, ?::timestamptz WHERE " + CLIENTE_PENDENTE + " "
				+ "ON CONFLICT ON CONSTRAINT formulario_de_ativacao_pkey DO UPDATE SET respostas = EXCLUDED.respostas, versao_do_formulario = EXCLUDED.versao_do_formulario, "
				+ "atualizado_em = EXCLUDED.atualizado_em WHERE formulario_de_ativacao.enviado_em IS NULL AND " + CLIENTE_PENDENTE)
				.params(JSON.writeValueAsString(respostas), VERSAO, agora, agora).update();
		if (gravadas == 0) {
			throw negado();
		}
		return ler();
	}

	/**
	 * Marca o formulário como enviado, uma vez só. A linha é lida com {@code FOR UPDATE} (um rascunho concorrente espera) e os campos obrigatórios são conferidos sobre o que está travado
	 * ({@code 422} com os que faltam); o {@code UPDATE} leva {@code enviado_em IS NULL} e o cliente {@code pendente} na própria condição. O segundo envio, inclusive o concorrente, recebe
	 * {@code 409 formulario_enviado}. Roda na transação de quem chama, junto com os aceites.
	 */
	public Formulario marcarEnviado() {
		var atual = linha(true).orElse(new Formulario(Map.of(), VERSAO, null, null));
		var erros = new Erros();
		if (atual.estado() == Estado.ENVIADO) {
			throw new ErroHttp(409, "formulario_enviado");
		}
		for (Campo campo : CAMPOS) {
			if (campo.obrigatorio() && !atual.respostas().containsKey(campo.nome())) {
				Pydantic.faltando(erros, Pydantic.loc("body", "respostas", campo.nome()));
			}
		}
		erros.lancarSeHouver();
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		int enviados = jdbc.sql("UPDATE formulario_de_ativacao SET enviado_em = ?, atualizado_em = ? WHERE enviado_em IS NULL AND " + CLIENTE_PENDENTE)
				.params(agora, agora)
				.update();
		if (enviados == 0) {
			throw negado();
		}
		return ler();
	}

	/** Por que a gravação não aconteceu: o cliente deixou de ser pendente ou o formulário já foi enviado. */
	private ErroHttp negado() {
		boolean pendente = Boolean.TRUE.equals(jdbc.sql("SELECT " + CLIENTE_PENDENTE).query(Boolean.class).single());
		return new ErroHttp(409, pendente ? "formulario_enviado" : "cliente_nao_pendente");
	}

	/** Apaga o formulário do cliente do contexto (o expurgo dos recusados, D19). */
	void apagar() {
		jdbc.sql("DELETE FROM formulario_de_ativacao").update();
	}

	private Optional<Formulario> linha() {
		return linha(false);
	}

	private Optional<Formulario> linha(boolean travar) {
		return jdbc
				.sql("SELECT respostas::text AS respostas, versao_do_formulario, enviado_em, atualizado_em FROM formulario_de_ativacao"
						+ (travar ? " FOR UPDATE" : ""))
				.query((rs, i) -> new Formulario(ordenadas(rs.getString("respostas")), rs.getInt("versao_do_formulario"), rs.getString("enviado_em"),
						rs.getString("atualizado_em")))
				.optional();
	}

	/** As respostas guardadas, na ordem dos campos da versão (e só texto). */
	private static Map<String, String> ordenadas(String json) {
		JsonNode no = JSON.readTree(json);
		var saida = new LinkedHashMap<String, String>();
		for (Campo campo : CAMPOS) {
			String nome = campo.nome();
			JsonNode valor = no.get(nome);
			if (valor != null && valor.isString()) {
				saida.put(nome, valor.asString());
			}
		}
		return saida;
	}
}
