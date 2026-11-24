package br.com.confirmia.assistente.central;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.ArgumentosDoPython;
import br.com.confirmia.assistente.agentes.ArgumentosDoPython.Parametro;
import br.com.confirmia.assistente.agentes.DadosDaConversa;
import br.com.confirmia.assistente.agentes.ExecutorDeFerramenta;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.BooleanNode;
import tools.jackson.databind.node.StringNode;

/**
 * Os executores das ferramentas {@code central_*}, por nome e na ordem em que o modelo as conhece. Cada um vincula os argumentos,
 * confere a conversa ({@link PermissaoDaCentral}) e só então chama o caso de uso. Nada que volta ao modelo leva o token, no
 * sucesso e no erro (o erro mantém a classe).
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class ExecutoresDaCentral {

	private static final Set<String> CAMPOS_LANCAR = Set.of("tipo", "valor", "categoria", "conta", "descricao", "data", "formaPagamento",
			"banco", "obs");
	private static final Set<String> CAMPOS_PESO = Set.of("pesoKg", "cinturaCm", "data", "obs");
	private static final Set<String> CAMPOS_REFEICAO = Set.of("kcal", "descricao", "seguiuDieta", "data");
	private static final Set<String> CAMPOS_TREINO = Set.of("modalidade", "duracaoMin", "distanciaKm", "grupoMuscular", "kcalGastas",
			"data", "obs");
	private static final Set<String> CAMPOS_ESTUDO = Set.of("assunto", "minutos", "data", "obs");

	private final ConfigDaCentral config;
	private final PermissaoDaCentral permissao;
	private final GravacaoNaCentral gravacao;
	private final DesfazerNaCentral desfazer;
	private final ConsultasDaCentral consultas;
	private final PendenciasDaCentral pendencias;
	private final ContasDaCentral contas;
	private final EdicoesDaCentral edicoes;
	private final InvestimentosDaCentral investimentos;
	private final Map<String, ExecutorDeFerramenta> executores = new LinkedHashMap<>();

	ExecutoresDaCentral(ConfigDaCentral config, PermissaoDaCentral permissao, GravacaoNaCentral gravacao, DesfazerNaCentral desfazer,
			ConsultasDaCentral consultas, PendenciasDaCentral pendencias, ContasDaCentral contas, EdicoesDaCentral edicoes,
			InvestimentosDaCentral investimentos) {
		this.config = config;
		this.permissao = permissao;
		this.gravacao = gravacao;
		this.desfazer = desfazer;
		this.consultas = consultas;
		this.pendencias = pendencias;
		this.contas = contas;
		this.edicoes = edicoes;
		this.investimentos = investimentos;
		registrar();
	}

	Map<String, ExecutorDeFerramenta> porNome() {
		return Collections.unmodifiableMap(executores);
	}

	/** Uma linha por ferramenta; a ordem é a de {@code central/ferramentas.json}. */
	private void registrar() {
		escrita("central_lancar", "/lancamentos", CAMPOS_LANCAR);
		escrita("central_peso", "/peso", CAMPOS_PESO);
		escrita("central_refeicao", "/refeicoes", CAMPOS_REFEICAO);
		escrita("central_treino", "/treinos", CAMPOS_TREINO);
		escrita("central_estudo", "/estudos", CAMPOS_ESTUDO);
		comArgumentos("central_desfazer", args -> desfazer.desfazer(args.get("chave")), "chave");
		comArgumentos("central_resumo", args -> consultas.resumo(args.containsKey("escopo") ? args.get("escopo") : StringNode.valueOf("tudo"),
				args.get("data")), "escopo", "data");
		comArgumentos("central_catalogo", args -> consultas.catalogo());
		comArgumentos("central_carteira", args -> consultas.carteira(args.containsKey("atualizar") ? args.get("atualizar") : BooleanNode.TRUE),
				"atualizar");
		consulta("central_fluxo_mes", "/fluxo/mes", "competencia");
		consulta("central_lancamentos", "/lancamentos", "busca", "competencia", "ano", "tipo", "categoria", "limite");
		consulta("central_metas", "/metas", "ano");
		consulta("central_saude", "/saude", "data");
		consulta("central_estudos", "/estudos", "ano");
		consulta("central_proventos", "/proventos", "ano", "mes");
		consulta("central_compras", "/compras");
		comArgumentos("central_revisao", args -> pendencias.revisao(args.get("competencia")), "competencia");
		comArgumentos("central_pendencia_criar", pendencias::criar, "titulo", "observacao", "prazo", "prioridade", "lembrar_em");
		comArgumentos("central_pendencias", pendencias::listar, "status", "ate");
		comArgumentos("central_pendencia_concluir", args -> pendencias.mudar(args.get("id"), "concluir"), "id");
		comArgumentos("central_pendencia_reabrir", args -> pendencias.mudar(args.get("id"), "reabrir"), "id");
		consulta("central_contas", "/contas-orcamento", "competencia");
		soCampos("central_conta_ajustar", contas::ajustar);
		soCampos("central_conta_encerrar", contas::encerrar);
		comId("central_lancamento_editar", edicoes::editarLancamento);
		comArgumentos("central_lancamento_excluir", args -> edicoes.excluirLancamento(args.get("id")), "id");
		comId("central_pendencia_editar", edicoes::editarPendencia);
		soCampos("central_conta_criar", edicoes::criarConta);
		comId("central_compra_comprar", edicoes::comprar);
		soCampos("central_movimentacao_lancar", investimentos::lancar);
		comArgumentos("central_movimentacoes", investimentos::consultar, "ativo", "desde", "ate", "tipo", "limite");
		comId("central_movimentacao_editar", investimentos::editar);
		comArgumentos("central_movimentacao_excluir", args -> investimentos.excluir(args.get("id")), "id");
		soCampos("central_saldo_manual", investimentos::saldoManual);
		soCampos("central_snapshot", investimentos::snapshot);
		comArgumentos("central_simular_aporte", args -> investimentos.simularAporte(args.get("valor")), "valor");
		comArgumentos("central_independencia", args -> investimentos.independencia());
	}

	/** O {@code _executor}: nada que volta ao modelo leva o token, no sucesso e no erro (o erro mantém a classe). */
	private ExecutorDeFerramenta executor(BiFunction<DadosDaConversa, JsonNode, String> funcao) {
		return (conversa, entrada) -> {
			try {
				return SemToken.trocar(funcao.apply(conversa, entrada), config.token());
			}
			catch (ErroCentral erro) {
				throw erro.comMensagem(SemToken.trocar(erro.getMessage(), config.token()));
			}
		};
	}

	private static Map<String, JsonNode> vincular(String funcao, List<Parametro> parametros, JsonNode entrada) {
		if (entrada == null || !entrada.isObject()) {
			throw new IllegalArgumentException("central." + funcao + "() argument after ** must be a mapping, not "
					+ ArgumentosDoPython.tipo(entrada));
		}
		return ArgumentosDoPython.vincular(funcao, parametros, entrada);
	}

	/** {@code f(conversa, **campos)}: qualquer nome vale, menos {@code conversa}. */
	private static Map<String, JsonNode> campos(String funcao, JsonNode entrada) {
		if (entrada == null || !entrada.isObject()) {
			throw new IllegalArgumentException("central." + funcao + "() argument after ** must be a mapping, not "
					+ ArgumentosDoPython.tipo(entrada));
		}
		if (entrada.has("conversa")) {
			throw new IllegalArgumentException(funcao + "() got multiple values for argument 'conversa'");
		}
		var campos = new LinkedHashMap<String, JsonNode>();
		for (var campo : entrada.properties()) {
			campos.put(campo.getKey(), campo.getValue());
		}
		return campos;
	}

	private static List<Parametro> opcionais(String... nomes) {
		var lista = new ArrayList<Parametro>();
		for (String nome : nomes) {
			lista.add(ArgumentosDoPython.opcional(nome));
		}
		return lista;
	}

	/** Só parâmetros nomeados opcionais: vincula, confere a conversa e chama o caso de uso com os argumentos. */
	private void comArgumentos(String nome, Function<Map<String, JsonNode>, String> funcao, String... parametros) {
		executores.put(nome, executor((conversa, entrada) -> {
			var args = vincular(nome, opcionais(parametros), entrada);
			permissao.conferir(conversa);
			return funcao.apply(args);
		}));
	}

	/** {@code f(conversa, id=None, **campos)}: o {@code id} é o parâmetro; o resto, os campos. */
	private void comId(String nome, BiFunction<JsonNode, Map<String, JsonNode>, String> funcao) {
		executores.put(nome, executor((conversa, entrada) -> {
			var campos = campos(nome, entrada);
			JsonNode id = campos.remove("id");
			permissao.conferir(conversa);
			return funcao.apply(id, campos);
		}));
	}

	/** {@code f(conversa, **campos)}: sem parâmetro além dos campos. */
	private void soCampos(String nome, Function<Map<String, JsonNode>, String> funcao) {
		executores.put(nome, executor((conversa, entrada) -> {
			var campos = campos(nome, entrada);
			permissao.conferir(conversa);
			return funcao.apply(campos);
		}));
	}

	private void escrita(String nome, String caminho, Set<String> permitidos) {
		executores.put(nome, executor((conversa, entrada) -> {
			var campos = campos(nome, entrada);
			permissao.conferir(conversa);
			return gravacao.escrever(caminho, campos, permitidos);
		}));
	}

	/** Consulta da RN-97: só argumentos nomeados, conferidos antes de validar. */
	private void consulta(String nome, String caminho, String... parametros) {
		comArgumentos(nome, args -> {
			var valores = new LinkedHashMap<String, JsonNode>();
			for (String parametro : parametros) {
				valores.put(parametro, args.get(parametro));
			}
			return consultas.consultaNova(caminho, ValoresDaCentral.parametros(valores));
		}, parametros);
	}
}
