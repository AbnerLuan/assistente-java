package br.com.confirmia.assistente.atendimento.assistente;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.IntegracaoDoPainel;
import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;
import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.Periodo;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * As sete ferramentas da assistente (at.py:196-528): só leem, com limites, e nunca recebem SQL nem caminho de arquivo. A permissão
 * por ferramenta (D11) é conferida ANTES de olhar os argumentos; só nome que está nas sete e é permitido à pessoa executa.
 * {@link #executar} nunca lança: argumento inválido, falha e ferramenta sem permissão viram texto legível para o modelo.
 */
@Component
@NoPerfilAtendimento
public class FerramentasDaAssistente {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	public static final int LIMITE_LOGS = 100;
	public static final int LIMITE_PEDIDOS = 50;
	public static final int LIMITE_MENSAGENS = 50;
	public static final int DIAS_MAXIMOS_DO_PERIODO = ArgumentosDaFerramenta.DIAS_MAXIMOS_DO_PERIODO;
	static final int CORTE_MENSAGEM_CLIENTE = 500;
	static final int CORTE_LOG = 1000;
	static final int CORTE_TRACEBACK = 1500;
	static final int CORTE_MOTIVO = 300;
	static final int CORTE_TEXTO_MENSAGEM = 2000;
	static final int CORTE_CONFIG = 1500;
	static final int MAX_DOCUMENTO = 80_000;
	static final long ID_MAXIMO = 1L << 62;

	private static final List<String> NIVEIS_DE_LOG = List.of("INFO", "WARNING", "ERROR");
	private static final List<String> NIVEIS = List.of("INFO", "WARNING", "ERROR", "CRITICAL");
	private static final List<String> NIVEIS_QUE_LEEM = List.of("ver", "editar");
	private static final String FUNCAO_DO_TEXTO_DO_CLIENTE = "atendimento_conversas";

	/** Permissão por ferramenta (D11): além de atendimento_assistente, a função de quem normalmente lê aquele dado. */
	private static final Map<String, String> FUNCAO_DA_FERRAMENTA = Map.of("mensagens_conversa", "atendimento_conversas", "buscar_logs", "logs",
			"situacao_integracao", "atendimento_integracao", "config_numero", "atendimento_integracao");

	/** O resultado para o modelo: o texto do envelope e se é erro. */
	public record Resultado(String texto, boolean erro) {
	}

	private record Ferramenta(String nome, String descricao, Map<String, Object> propriedades, List<String> obrigatorios,
			Function<Map<String, Object>, Object> funcao) {

		Map<String, Object> esquema() {
			var esquema = new LinkedHashMap<String, Object>();
			esquema.put("type", "object");
			esquema.put("properties", propriedades);
			esquema.put("required", obrigatorios);
			esquema.put("additionalProperties", false);
			return esquema;
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final MascaraDaAssistente mascara;
	private final PromptDaAssistente prompt;
	private final IntegracaoDoPainel integracao;
	private final boolean noTeste;
	private final List<Ferramenta> registro = new ArrayList<>();
	private final Map<String, Function<Map<String, Object>, Object>> trocadas = new ConcurrentHashMap<>();

	FerramentasDaAssistente(JdbcClient jdbc, Clock relogio, MascaraDaAssistente mascara, PromptDaAssistente prompt, IntegracaoDoPainel integracao,
			Environment ambiente) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.mascara = mascara;
		this.prompt = prompt;
		this.integracao = integracao;
		this.noTeste = ambiente.acceptsProfiles(Profiles.of("test"));
		var periodo = new LinkedHashMap<String, Object>();
		periodo.put("desde", propriedade("string", "Início do período (ISO, hora local do servidor). Padrão: 24 h antes de 'ate'."));
		periodo.put("ate", propriedade("string", "Fim do período (ISO). Padrão: agora. O período tem no máximo 7 dias."));

		var logs = new LinkedHashMap<>(periodo);
		var nivelComEnum = new LinkedHashMap<String, Object>();
		nivelComEnum.put("type", "string");
		nivelComEnum.put("enum", NIVEIS_DE_LOG);
		nivelComEnum.put("description", "Nível mínimo. Padrão: INFO.");
		logs.put("nivel", nivelComEnum);
		logs.put("origem", propriedade("string", "Prefixo do nome do logger."));
		logs.put("busca", propriedade("string", "Texto na mensagem ou no traceback."));
		logs.put("limite", inteiroComLimites(LIMITE_LOGS, "Padrão 50."));
		registro.add(new Ferramenta("buscar_logs", "Registros do log do servidor (últimos 7 dias), do mais recente para o mais antigo.", logs,
				List.of(), this::buscarLogs));

		registro.add(new Ferramenta("estado_numeros", "Cada número: apelido, final do telefone, conexão, última mensagem, modo e alertas.",
				new LinkedHashMap<>(), List.of(), this::estadoNumeros));

		registro.add(new Ferramenta("situacao_integracao", "A situação da integração com o endpoint ou gateway da empresa (a mesma da tela "
				+ "Integração técnica), com os últimos erros. Sem segredos.", new LinkedHashMap<>(), List.of(), this::situacaoIntegracao));

		var pedidos = new LinkedHashMap<>(periodo);
		pedidos.put("numero_id", propriedade("integer", "Só deste número."));
		pedidos.put("conversa_id", propriedade("integer", "Só desta conversa."));
		pedidos.put("so_erros", propriedade("boolean", "Só os pedidos com erro."));
		pedidos.put("limite", inteiroComLimites(LIMITE_PEDIDOS, "Padrão 20."));
		registro.add(new Ferramenta("pedidos_recentes", "Pedidos ao provedor de IA ou gateway: horário, modo, status HTTP, duração, ação, erro, "
				+ "status do gateway e a mensagem do cliente (cortada).", pedidos, List.of(), this::pedidosRecentes));

		var config = new LinkedHashMap<String, Object>();
		config.put("numero_id", Map.of("type", "integer"));
		registro.add(new Ferramenta("config_numero", "A configuração de atendimento de um número (modo, horário, limites, instruções da IA). "
				+ "Sem segredos.", config, List.of("numero_id"), this::configNumero));

		var mensagens = new LinkedHashMap<String, Object>();
		mensagens.put("conversa_id", Map.of("type", "integer"));
		mensagens.put("limite", inteiroComLimites(LIMITE_MENSAGENS, "Padrão 20."));
		registro.add(new Ferramenta("mensagens_conversa", "As últimas mensagens de uma conversa do atendimento (cliente, IA e atendente).",
				mensagens, List.of("conversa_id"), this::mensagensConversa));

		var documento = new LinkedHashMap<String, Object>();
		var nome = new LinkedHashMap<String, Object>();
		nome.put("type", "string");
		nome.put("enum", PromptDaAssistente.DOCUMENTOS);
		documento.put("nome", nome);
		registro.add(new Ferramenta("ler_documento", "Um documento da documentação técnica.", documento, List.of("nome"), this::lerDocumento));
	}

	private static Map<String, Object> propriedade(String tipo, String descricao) {
		var p = new LinkedHashMap<String, Object>();
		p.put("type", tipo);
		p.put("description", descricao);
		return p;
	}

	private static Map<String, Object> inteiroComLimites(int maximo, String descricao) {
		var p = new LinkedHashMap<String, Object>();
		p.put("type", "integer");
		p.put("minimum", 1);
		p.put("maximum", maximo);
		p.put("description", descricao);
		return p;
	}

	// --- permissão (D11) ---

	private static boolean temFuncao(Map<String, String> permissoes, String funcao) {
		String nivel = permissoes == null ? null : permissoes.get(funcao);
		return nivel != null && NIVEIS_QUE_LEEM.contains(nivel);
	}

	/** {@code permissoes}: {função: nível} de quem pergunta; nulo ou vazio não dá nenhuma função além das livres. */
	public boolean ferramentaPermitida(String nome, Map<String, String> permissoes) {
		String funcao = FUNCAO_DA_FERRAMENTA.get(nome);
		return funcao == null || temFuncao(permissoes, funcao);
	}

	/** As definições para o modelo: as sete, na ordem, filtradas pela pessoa. */
	public List<Map<String, Object>> definicoes(Map<String, String> permissoes) {
		return definicoes(permissoes, false);
	}

	/** As sete: só a chamada interna, sem pessoa por trás. */
	public List<Map<String, Object>> definicoes() {
		return definicoes(null, true);
	}

	private List<Map<String, Object>> definicoes(Map<String, String> permissoes, boolean todas) {
		var saida = new ArrayList<Map<String, Object>>();
		for (Ferramenta f : registro) {
			if (todas || ferramentaPermitida(f.nome(), permissoes)) {
				var definicao = new LinkedHashMap<String, Object>();
				definicao.put("name", f.nome());
				definicao.put("description", f.descricao());
				definicao.put("input_schema", f.esquema());
				saida.add(definicao);
			}
		}
		return saida;
	}

	// --- execução ---

	/** Todas as permissões: só a chamada interna. */
	public Resultado executar(String nome, Object args) {
		return executar(nome, args, null, true);
	}

	public Resultado executar(String nome, Object args, Map<String, String> permissoes) {
		return executar(nome, args, permissoes, false);
	}

	@SuppressWarnings("unchecked")
	private Resultado executar(String nome, Object args, Map<String, String> permissoes, boolean todas) {
		Ferramenta ferramenta = null;
		for (Ferramenta f : registro) {
			if (f.nome().equals(nome)) {
				ferramenta = f;
			}
		}
		if (ferramenta == null) {
			return new Resultado(mascara.serializarSaida("desconhecida", Map.of("erro", "ferramenta desconhecida")), true);
		}
		if (!todas && !ferramentaPermitida(nome, permissoes)) {
			return new Resultado(mascara.serializarSaida(nome, Map.of("erro", "ferramenta não disponível: a pessoa que perguntou não tem "
					+ "permissão para esses dados")), true);
		}
		try {
			if (!(args instanceof Map<?, ?> mapa)) {
				throw new ArgumentoInvalido("os argumentos precisam ser um objeto");
			}
			var desconhecidos = new TreeSet<String>(PONTOS_DE_CODIGO);
			for (Object chave : mapa.keySet()) {
				if (!ferramenta.propriedades().containsKey(chave)) {
					desconhecidos.add(String.valueOf(chave));
				}
			}
			if (!desconhecidos.isEmpty()) {
				throw new ArgumentoInvalido("argumento(s) desconhecido(s): " + String.join(", ", desconhecidos));
			}
			Object dados = trocadas.getOrDefault(nome, ferramenta.funcao()).apply((Map<String, Object>) mapa);
			if ("pedidos_recentes".equals(nome) && !todas && !temFuncao(permissoes, FUNCAO_DO_TEXTO_DO_CLIENTE)) {
				dados = semTextoDoCliente((Map<String, Object>) dados);
			}
			return new Resultado(mascara.serializarSaida(nome, dados), false);
		}
		catch (ArgumentoInvalido invalido) {
			return new Resultado(mascara.serializarSaida(nome, Map.of("erro", invalido.getMessage())), true);
		}
		catch (Exception falha) {
			// Só o tipo: a mensagem de uma exceção pode carregar SQL ou parte dos dados
			log.error("Assistente técnica: falha na ferramenta {} ({})", nome, falha.getClass().getSimpleName());
			return new Resultado(mascara.serializarSaida(nome, Map.of("erro", "a ferramenta falhou ao ler os dados")), true);
		}
	}

	/** A ordem de {@code sorted(map(str, ...))} do Python: por ponto de código, não por unidade UTF-16. */
	private static final Comparator<String> PONTOS_DE_CODIGO = (a, b) -> {
		int i = 0;
		int j = 0;
		while (i < a.length() && j < b.length()) {
			int x = a.codePointAt(i);
			int y = b.codePointAt(j);
			if (x != y) {
				return Integer.compare(x, y);
			}
			i += Character.charCount(x);
			j += Character.charCount(y);
		}
		return Integer.compare(a.length() - i, b.length() - j);
	};

	@SuppressWarnings("unchecked")
	private static Map<String, Object> semTextoDoCliente(Map<String, Object> dados) {
		var saida = new LinkedHashMap<>(dados);
		var pedidos = new ArrayList<Map<String, Object>>();
		for (Object p : (List<Object>) dados.get("pedidos")) {
			var sem = new LinkedHashMap<>((Map<String, Object>) p);
			sem.remove("mensagem_cliente");
			pedidos.add(sem);
		}
		saida.put("pedidos", pedidos);
		saida.put("aviso", "o texto das mensagens do cliente foi omitido: falta permissão nas conversas");
		return saida;
	}

	// --- só no profile test: o espião (o monkeypatch do Python) ---

	/** O {@code monkeypatch} de {@code FERRAMENTAS[...]["funcao"]}: devolve os dados; a permissão e o envelope continuam os da produção. */
	public void substituirParaTeste(String nome, Function<Map<String, Object>, Object> funcao) {
		exigirTeste();
		trocadas.put(nome, funcao);
	}

	public void restaurarTodasParaTeste() {
		exigirTeste();
		trocadas.clear();
	}

	private void exigirTeste() {
		if (!noTeste) {
			throw new IllegalStateException("só no profile test");
		}
	}

	// --- as sete ---

	private Periodo periodo(Map<String, Object> args) {
		return ArgumentosDaFerramenta.periodo(args, relogio);
	}

	private Object buscarLogs(Map<String, Object> args) {
		Periodo p = periodo(args);
		String nivel = ArgumentosDaFerramenta.texto(args, "nivel", 10);
		if (nivel == null) {
			nivel = "INFO";
		}
		if (!NIVEIS_DE_LOG.contains(nivel)) {
			throw new ArgumentoInvalido("nivel precisa ser um de " + String.join(", ", NIVEIS_DE_LOG));
		}
		String origem = ArgumentosDaFerramenta.texto(args, "origem", 200);
		String busca = ArgumentosDaFerramenta.texto(args, "busca", 200);
		Long limite = ArgumentosDaFerramenta.inteiro(args, "limite", 1, LIMITE_LOGS, 50L);
		List<String> niveis = NIVEIS.subList(NIVEIS.indexOf(nivel), NIVEIS.size());
		var filtros = new ArrayList<String>(
				List.of("criado_em >= ?", "criado_em <= ?", "nivel IN (" + String.join(",", Collections.nCopies(niveis.size(), "?")) + ")"));
		var params = new ArrayList<Object>(List.of(p.desde(), p.ate()));
		params.addAll(niveis);
		if (origem != null) {
			filtros.add("origem LIKE ? ESCAPE '\\'");
			params.add(escaparLike(origem) + "%");
		}
		if (busca != null) {
			filtros.add("(mensagem LIKE ? ESCAPE '\\' OR traceback LIKE ? ESCAPE '\\')");
			params.add("%" + escaparLike(busca) + "%");
			params.add("%" + escaparLike(busca) + "%");
		}
		params.add(limite);
		var linhas = jdbc.sql("SELECT id, criado_em, nivel, origem, mensagem, traceback FROM log_servidor WHERE " + String.join(" AND ", filtros)
				+ " ORDER BY id DESC LIMIT ?").params(params).query().listOfRows();
		var registros = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			var r = new LinkedHashMap<String, Object>();
			r.put("id", linha.get("id"));
			r.put("em", linha.get("criado_em"));
			r.put("nivel", linha.get("nivel"));
			r.put("origem", linha.get("origem"));
			r.put("mensagem", mascara.cortarSeTexto(linha.get("mensagem"), CORTE_LOG));
			r.put("traceback", mascara.cortarSeTexto(linha.get("traceback"), CORTE_TRACEBACK));
			registros.add(r);
		}
		var saida = new LinkedHashMap<String, Object>();
		var periodo = new LinkedHashMap<String, Object>();
		periodo.put("desde", p.desde());
		periodo.put("ate", p.ate());
		saida.put("periodo", periodo);
		saida.put("nivel_minimo", nivel);
		saida.put("total", linhas.size());
		saida.put("registros", registros);
		return saida;
	}

	private static String escaparLike(String texto) {
		return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private Object estadoNumeros(Map<String, Object> args) {
		var ultimas = new HashMap<Long, Object>();
		for (var linha : jdbc.sql("SELECT c.numero_id, max(m.criado_em) AS em FROM mensagem m JOIN conversa c ON c.id = m.conversa_id "
				+ "GROUP BY c.numero_id").query().listOfRows()) {
			ultimas.put(((Number) linha.get("numero_id")).longValue(), linha.get("em"));
		}
		var aguardando = new HashMap<Long, Long>();
		for (var linha : jdbc.sql("SELECT c.numero_id, count(*) AS n FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id "
				+ "WHERE a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL GROUP BY c.numero_id").query().listOfRows()) {
			aguardando.put(((Number) linha.get("numero_id")).longValue(), ((Number) linha.get("n")).longValue());
		}
		var linhas = jdbc.sql("SELECT n.id, n.apelido, n.telefone, n.status, n.status_em, n.ativo, "
				+ "coalesce(c.modo, 'desligado') AS modo, coalesce(c.papel, 'atendimento') AS papel, c.horario_json, c.grupo_interno_jid "
				+ "FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id ORDER BY n.id").query().listOfRows();
		var numeros = new ArrayList<Map<String, Object>>();
		for (var n : linhas) {
			long id = ((Number) n.get("id")).longValue();
			Object status = n.get("status");
			boolean ativo = verdadeiro(n.get("ativo"));
			boolean desligado = "desligado".equals(n.get("modo"));
			var alertas = new ArrayList<String>();
			if (!ativo) {
				alertas.add("número inativo");
			}
			if (!"conectado".equals(status)) {
				alertas.add("conexão: " + (status == null ? "None" : status));
			}
			if (!desligado && !verdadeiro(n.get("grupo_interno_jid"))) {
				alertas.add("sem grupo interno configurado");
			}
			Object horario = n.get("horario_json");
			if (!desligado && (horario == null || "".equals(horario) || "{}".equals(horario))) {
				alertas.add("sem horário de atendimento");
			}
			if (aguardando.getOrDefault(id, 0L) != 0) {
				alertas.add(aguardando.get(id) + " conversa(s) aguardando atendente");
			}
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", n.get("id"));
			item.put("apelido", n.get("apelido"));
			item.put("telefone_final", ArgumentosDaFerramenta.finalDoTelefone((String) n.get("telefone")));
			item.put("estado_conexao", status);
			item.put("estado_conexao_em", n.get("status_em"));
			item.put("ativo", ativo);
			item.put("ultima_mensagem_em", ultimas.get(id));
			item.put("modo", n.get("modo"));
			item.put("papel", n.get("papel"));
			item.put("alertas", alertas);
			numeros.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numeros", numeros);
		return saida;
	}

	/** O {@code bool(x)} do Python sobre um valor do banco. */
	private static boolean verdadeiro(Object valor) {
		if (valor == null) {
			return false;
		}
		if (valor instanceof Number n) {
			return n.doubleValue() != 0;
		}
		if (valor instanceof String s) {
			return !s.isEmpty();
		}
		return true;
	}

	private Object situacaoIntegracao(Map<String, Object> args) {
		return integracao.situacao();
	}

	private Object pedidosRecentes(Map<String, Object> args) {
		Periodo p = periodo(args);
		Long limite = ArgumentosDaFerramenta.inteiro(args, "limite", 1, LIMITE_PEDIDOS, 20L);
		Long numeroId = ArgumentosDaFerramenta.inteiro(args, "numero_id", 1, ID_MAXIMO, null);
		Long conversaId = ArgumentosDaFerramenta.inteiro(args, "conversa_id", 1, ID_MAXIMO, null);
		Object soErros = args.containsKey("so_erros") ? args.get("so_erros") : Boolean.FALSE;
		if (!(soErros instanceof Boolean erros)) {
			throw new ArgumentoInvalido("so_erros precisa ser verdadeiro ou falso");
		}
		// iniciado_em é gravado com segundos
		String desde = p.desde().substring(0, 19);
		String ate = p.ate().substring(0, 19);
		var filtros = new ArrayList<String>(List.of("p.iniciado_em >= ?", "p.iniciado_em <= ?"));
		var params = new ArrayList<Object>(List.of(desde, ate));
		if (numeroId != null) {
			filtros.add("c.numero_id = ?");
			params.add(numeroId);
		}
		if (conversaId != null) {
			filtros.add("p.conversa_id = ?");
			params.add(conversaId);
		}
		if (erros) {
			filtros.add("coalesce(p.erro, '') != ''");
		}
		params.add(limite);
		// Nunca mensagens_json: o texto do cliente vem da mensagem que gerou o pedido, cortado
		var linhas = jdbc.sql("SELECT p.pedido_id, p.conversa_id, c.numero_id, p.modo, p.provedor, p.transporte, p.iniciado_em, p.concluido_em, "
				+ "p.http_status, p.duracao_ms, p.acao, p.erro, p.gateway_status, p.motivo, m.conteudo AS mensagem_cliente "
				+ "FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id "
				+ "LEFT JOIN mensagem m ON m.id = p.ultima_msg_cliente_id WHERE " + String.join(" AND ", filtros)
				+ " ORDER BY p.id DESC LIMIT ?").params(params).query().listOfRows();
		var pedidos = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			var pedido = new LinkedHashMap<String, Object>();
			linha.forEach((k, v) -> {
				if (!"mensagem_cliente".equals(k) && !"motivo".equals(k)) {
					pedido.put(k, v);
				}
			});
			pedido.put("motivo", mascara.cortarSeTexto(linha.get("motivo"), CORTE_MOTIVO));
			pedido.put("mensagem_cliente", mascara.cortarSeTexto(linha.get("mensagem_cliente"), CORTE_MENSAGEM_CLIENTE));
			pedidos.add(pedido);
		}
		var saida = new LinkedHashMap<String, Object>();
		var periodo = new LinkedHashMap<String, Object>();
		periodo.put("desde", desde);
		periodo.put("ate", ate);
		saida.put("periodo", periodo);
		saida.put("total", linhas.size());
		saida.put("pedidos", pedidos);
		return saida;
	}

	private Object configNumero(Map<String, Object> args) {
		Long numeroId = ArgumentosDaFerramenta.inteiro(args, "numero_id", 1, ID_MAXIMO, null);
		if (numeroId == null) {
			throw new ArgumentoInvalido("numero_id é obrigatório");
		}
		var numero = jdbc.sql("SELECT id, apelido, telefone, status, ativo FROM numero WHERE id = ?").param(numeroId).query().listOfRows();
		if (numero.isEmpty()) {
			throw new ArgumentoInvalido("não existe número com id " + numeroId);
		}
		// Leitura pura: criar a linha de configuração que falta seria escrita
		var cfgs = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numeroId).query().listOfRows();
		Map<String, Object> cfg = cfgs.isEmpty() ? null : cfgs.get(0);
		var n = numero.get(0);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numero_id", numeroId);
		saida.put("apelido", n.get("apelido"));
		saida.put("telefone_final", ArgumentosDaFerramenta.finalDoTelefone((String) n.get("telefone")));
		saida.put("estado_conexao", n.get("status"));
		saida.put("ativo", verdadeiro(n.get("ativo")));
		saida.put("configuracao_gravada", cfg != null);
		if (cfg != null) {
			cfg.forEach((campo, valor) -> {
				if (!List.of("numero_id", "comandos_autorizados_json", "grupo_interno_jid").contains(campo)) {
					saida.put(campo, mascara.cortarSeTexto(valor, CORTE_CONFIG));
				}
			});
			saida.put("grupo_interno_configurado", verdadeiro(cfg.get("grupo_interno_jid")));
			saida.put("comandos_autorizados_quantidade", quantidadeDeComandos(cfg.get("comandos_autorizados_json")));
		}
		return saida;
	}

	/** O {@code len(json.loads(x or "[]"))}: JSON inválido é nulo (o {@code ValueError}); número ou nulo é o {@code TypeError}. */
	private static Object quantidadeDeComandos(Object json) {
		String texto = json == null || "".equals(json) ? "[]" : json.toString();
		Object lido;
		try {
			lido = JsonDoPythonLido.ler(texto);
		}
		catch (JsonDoPythonLido.JsonInvalido invalido) {
			return null;
		}
		if (lido instanceof List<?> lista) {
			return lista.size();
		}
		if (lido instanceof Map<?, ?> mapa) {
			return mapa.size();
		}
		if (lido instanceof String s) {
			return s.codePointCount(0, s.length());
		}
		throw new IllegalStateException("tipo sem len()");
	}

	private Object mensagensConversa(Map<String, Object> args) {
		Long conversaId = ArgumentosDaFerramenta.inteiro(args, "conversa_id", 1, ID_MAXIMO, null);
		if (conversaId == null) {
			throw new ArgumentoInvalido("conversa_id é obrigatório");
		}
		Long limite = ArgumentosDaFerramenta.inteiro(args, "limite", 1, LIMITE_MENSAGENS, 20L);
		var conversas = jdbc.sql("SELECT id, numero_id, jid FROM conversa WHERE id = ? AND destino_tipo = 'MODULO' AND destino_modulo = 'atendimento'")
				.param(conversaId).query().listOfRows();
		if (conversas.isEmpty()) {
			throw new ArgumentoInvalido("não existe conversa de atendimento com id " + conversaId);
		}
		var conversa = conversas.get(0);
		var linhas = new ArrayList<>(jdbc.sql("SELECT id, papel, conteudo, criado_em, pedido_id FROM mensagem WHERE conversa_id = ? ORDER BY id DESC LIMIT ?")
				.params(conversaId, limite).query().listOfRows());
		Collections.reverse(linhas);
		var autores = Map.of("user", "cliente", "assistant", "ia", "atendente", "atendente");
		var mensagens = new ArrayList<Map<String, Object>>();
		for (var m : linhas) {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", m.get("id"));
			item.put("autor", autores.getOrDefault(m.get("papel"), (String) m.get("papel")));
			item.put("em", m.get("criado_em"));
			item.put("texto", mascara.cortarSeTexto(m.get("conteudo"), CORTE_TEXTO_MENSAGEM));
			item.put("pedido_id", m.get("pedido_id"));
			mensagens.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("conversa_id", conversaId);
		saida.put("numero_id", conversa.get("numero_id"));
		saida.put("cliente_telefone_final", ArgumentosDaFerramenta.finalDoTelefone((String) conversa.get("jid")));
		saida.put("total", linhas.size());
		saida.put("mensagens", mensagens);
		return saida;
	}

	/** Package-private: o corte de 80.000 só se vê aqui (o envelope corta a saída inteira em 60.000). */
	Object lerDocumento(Map<String, Object> args) {
		String nome = ArgumentosDaFerramenta.texto(args, "nome", 60);
		if (nome == null) {
			throw new ArgumentoInvalido("nome é obrigatório; use um de " + String.join(", ", PromptDaAssistente.DOCUMENTOS));
		}
		String texto = prompt.textoDoDocumento(nome);
		if (texto == null) {
			throw new ArgumentoInvalido("o documento não está disponível neste servidor");
		}
		texto = mascara.limparDocumento(texto);
		if (texto.codePointCount(0, texto.length()) > MAX_DOCUMENTO) {
			texto = MascaraDaAssistente.primeiros(texto, MAX_DOCUMENTO) + MascaraDaAssistente.MARCA_CORTE;
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("nome", nome);
		saida.put("conteudo", texto);
		return saida;
	}
}
