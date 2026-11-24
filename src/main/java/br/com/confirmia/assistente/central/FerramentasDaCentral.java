package br.com.confirmia.assistente.central;

import java.io.IOException;
import java.time.Clock;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.CentralDoCerebro;
import br.com.confirmia.assistente.agentes.DadosDaConversa;
import br.com.confirmia.assistente.agentes.ExecutorDeFerramenta;
import br.com.confirmia.assistente.conversas.HistoricoMigrado;
import br.com.confirmia.assistente.agentes.ArgumentosDoPython;
import br.com.confirmia.assistente.agentes.ArgumentosDoPython.Parametro;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.BooleanNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A integração com a Central (central.py): as ferramentas {@code central_*}, os executores, a regra de em que conversa valem e o
 * turno em volta do laço. Só no PESSOAL; troca o padrão vazio da spec 10. Os executores só rodam na conversa do dono da Central
 * (CENTRAL_NUMERO, ou MEU_NUMERO se estiver vazio), no número principal (garantia 6), e nada que volta ao modelo leva o token.
 */
@Component
@Primary
@Conditional(SoNoPerfil.Pessoal.class)
public class FerramentasDaCentral implements CentralDoCerebro {

	private static final Set<String> CAMPOS_LANCAR = Set.of("tipo", "valor", "categoria", "conta", "descricao", "data", "formaPagamento",
			"banco", "obs");
	private static final Set<String> CAMPOS_PESO = Set.of("pesoKg", "cinturaCm", "data", "obs");
	private static final Set<String> CAMPOS_REFEICAO = Set.of("kcal", "descricao", "seguiuDieta", "data");
	private static final Set<String> CAMPOS_TREINO = Set.of("modalidade", "duracaoMin", "distanciaKm", "grupoMuscular", "kcalGastas",
			"data", "obs");
	private static final Set<String> CAMPOS_ESTUDO = Set.of("assunto", "minutos", "data", "obs");

	/** O turno anterior, que o {@code encerrarTurno} restaura (o {@code reset} do ContextVar). */
	private record Marcador(TurnoDaCentral anterior) {
	}

	private final ConfigDaCentral config;
	private final JdbcClient jdbc;
	private final HistoricoMigrado historico;
	private final ThreadLocal<TurnoDaCentral> turno = new ThreadLocal<>();
	private final GravacaoNaCentral gravacao;
	private final DesfazerNaCentral desfazer;
	private final ConsultasDaCentral consultas;
	private final PendenciasDaCentral pendencias;
	private final ContasDaCentral contas;
	private final EdicoesDaCentral edicoes;
	private final InvestimentosDaCentral investimentos;
	private final Clock relogio;
	private final List<JsonNode> ferramentas;
	private final Map<String, ExecutorDeFerramenta> executores = new LinkedHashMap<>();

	FerramentasDaCentral(ConfigDaCentral config, ClienteDaCentral cliente, JdbcClient jdbc, HistoricoMigrado historico,
			Monotonico monotonico, Clock relogio) {
		this.config = config;
		this.jdbc = jdbc;
		this.historico = historico;
		this.gravacao = new GravacaoNaCentral(cliente, this::turnoAtual);
		this.desfazer = new DesfazerNaCentral(cliente, monotonico, turno::get);
		this.consultas = new ConsultasDaCentral(cliente);
		this.relogio = relogio;
		this.pendencias = new PendenciasDaCentral(gravacao, consultas, cliente, relogio);
		this.contas = new ContasDaCentral(gravacao, this::turnoAtual);
		this.edicoes = new EdicoesDaCentral(gravacao, pendencias, this::turnoAtual);
		this.investimentos = new InvestimentosDaCentral(gravacao, consultas, this::turnoAtual);
		this.ferramentas = carregarFerramentas();
		registrarExecutores();
	}

	private static List<JsonNode> carregarFerramentas() {
		try (InputStream entrada = FerramentasDaCentral.class.getResourceAsStream("/central/ferramentas.json")) {
			var lista = new ArrayList<JsonNode>();
			JsonMapper.builder().build().readTree(new String(entrada.readAllBytes(), StandardCharsets.UTF_8)).forEach(lista::add);
			return List.copyOf(lista);
		}
		catch (IOException erro) {
			throw new IllegalStateException("central/ferramentas.json ilegível", erro);
		}
	}

	// --- o encaixe do cérebro ---

	@Override
	public List<JsonNode> ferramentas() {
		return ferramentas;
	}

	@Override
	public Map<String, ExecutorDeFerramenta> executores() {
		return executores;
	}

	/** {@code conversa_permitida}: individual, do dono, no número principal. */
	@Override
	public boolean conversaPermitida(DadosDaConversa conversa) {
		String dono = jidDoDono();
		return dono != null && "individual".equals(conversa.tipoJid()) && dono.equals(conversa.jid()) && noNumeroPrincipal(conversa);
	}

	@Override
	public Object iniciarTurno(String mensagemId) {
		// Antes de guardar: um id que não codifica (surrogate solto) falha sem deixar turno pendurado
		var novo = TurnoDaCentral.novo(mensagemId, relogio);
		var marcador = new Marcador(turno.get());
		turno.set(novo);
		return marcador;
	}

	@Override
	public void encerrarTurno(Object marcador) {
		if (marcador instanceof Marcador m) {
			if (m.anterior() == null) {
				turno.remove();
			}
			else {
				turno.set(m.anterior());
			}
		}
	}

	/** Fora de conversar não há turno: cada chamada vale por um turno novo, aleatório. */
	private TurnoDaCentral turnoAtual() {
		TurnoDaCentral atual = turno.get();
		return atual != null ? atual : TurnoDaCentral.novo(null, relogio);
	}

	// --- o dono ---

	private String jidDoDono() {
		return ConfigDaCentral.jidDoDono(config.numero(), historico.meuJid());
	}

	/** O número da conversa é o principal ({@code numero WHERE principal = 1}), lido a cada chamada. */
	private boolean noNumeroPrincipal(DadosDaConversa conversa) {
		Long principal = jdbc.sql("SELECT id FROM numero WHERE principal = 1").query(Long.class).optional().orElse(null);
		if (principal == null) {
			return false;
		}
		Long doNumero = jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversa.id()).query(Long.class).optional()
				.orElse(null);
		return principal.equals(doNumero);
	}

	private void conferir(DadosDaConversa conversa) {
		String dono = jidDoDono();
		if (dono == null) {
			// Nunca cai para aceitar qualquer conversa: configuração errada recusa todas
			throw new ErroCentral("CENTRAL_NUMERO inválido: a integração com a Central está bloqueada até ser corrigido.");
		}
		if (!dono.equals(conversa.jid()) || !noNumeroPrincipal(conversa)) {
			throw new ErroCentral(
					"A integração com a Central só funciona na conversa do dono da Central; aqui ela não pode ser usada.");
		}
		if (!config.configurada()) {
			throw new ErroCentral("A integração com a Central não está configurada (faltam CENTRAL_URL e CENTRAL_TOKEN).");
		}
	}

	// --- os executores (D12) ---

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

	/** {@code f(conversa, id=None, **campos)}: o {@code id} é o parâmetro; o resto, os campos. */
	private void comId(String nome, java.util.function.BiFunction<JsonNode, Map<String, JsonNode>, String> funcao) {
		executores.put(nome, executor((conversa, entrada) -> {
			var campos = campos(nome, entrada);
			JsonNode id = campos.remove("id");
			conferir(conversa);
			return funcao.apply(id, campos);
		}));
	}

	/** {@code f(conversa, **campos)}: sem parâmetro além dos campos. */
	private void soCampos(String nome, java.util.function.Function<Map<String, JsonNode>, String> funcao) {
		executores.put(nome, executor((conversa, entrada) -> {
			var campos = campos(nome, entrada);
			conferir(conversa);
			return funcao.apply(campos);
		}));
	}

	private void escrita(String nome, String caminho, Set<String> permitidos) {
		executores.put(nome, executor((conversa, entrada) -> {
			var campos = campos(nome, entrada);
			conferir(conversa);
			return gravacao.escrever(caminho, campos, permitidos);
		}));
	}

	private static List<Parametro> opcionais(String... nomes) {
		var lista = new ArrayList<Parametro>();
		for (String nome : nomes) {
			lista.add(ArgumentosDoPython.opcional(nome));
		}
		return lista;
	}

	/** Consulta da RN-97: só argumentos nomeados, conferidos antes de validar. */
	private void consulta(String nome, String caminho, String... parametros) {
		executores.put(nome, executor((conversa, entrada) -> {
			var args = vincular(nome, opcionais(parametros), entrada);
			conferir(conversa);
			var valores = new LinkedHashMap<String, JsonNode>();
			for (String parametro : parametros) {
				valores.put(parametro, args.get(parametro));
			}
			return consultas.consultaNova(caminho, ValoresDaCentral.parametros(valores));
		}));
	}

	private void registrarExecutores() {
		escrita("central_lancar", "/lancamentos", CAMPOS_LANCAR);
		escrita("central_peso", "/peso", CAMPOS_PESO);
		escrita("central_refeicao", "/refeicoes", CAMPOS_REFEICAO);
		escrita("central_treino", "/treinos", CAMPOS_TREINO);
		escrita("central_estudo", "/estudos", CAMPOS_ESTUDO);
		executores.put("central_desfazer", executor((conversa, entrada) -> {
			var args = vincular("central_desfazer", opcionais("chave"), entrada);
			conferir(conversa);
			return desfazer.desfazer(args.get("chave"));
		}));
		executores.put("central_resumo", executor((conversa, entrada) -> {
			var args = vincular("central_resumo", opcionais("escopo", "data"), entrada);
			conferir(conversa);
			var escopo = args.containsKey("escopo") ? args.get("escopo") : tools.jackson.databind.node.StringNode.valueOf("tudo");
			return consultas.resumo(escopo, args.get("data"));
		}));
		executores.put("central_catalogo", executor((conversa, entrada) -> {
			vincular("central_catalogo", List.of(), entrada);
			conferir(conversa);
			return consultas.catalogo();
		}));
		executores.put("central_carteira", executor((conversa, entrada) -> {
			var args = vincular("central_carteira", opcionais("atualizar"), entrada);
			conferir(conversa);
			return consultas.carteira(args.containsKey("atualizar") ? args.get("atualizar") : BooleanNode.TRUE);
		}));
		consulta("central_fluxo_mes", "/fluxo/mes", "competencia");
		consulta("central_lancamentos", "/lancamentos", "busca", "competencia", "ano", "tipo", "categoria", "limite");
		consulta("central_metas", "/metas", "ano");
		consulta("central_saude", "/saude", "data");
		consulta("central_estudos", "/estudos", "ano");
		consulta("central_proventos", "/proventos", "ano", "mes");
		consulta("central_compras", "/compras");
		executores.put("central_revisao", executor((conversa, entrada) -> {
			var args = vincular("central_revisao", opcionais("competencia"), entrada);
			conferir(conversa);
			return pendencias.revisao(args.get("competencia"));
		}));
		executores.put("central_pendencia_criar", executor((conversa, entrada) -> {
			var args = vincular("central_pendencia_criar", opcionais("titulo", "observacao", "prazo", "prioridade", "lembrar_em"),
					entrada);
			conferir(conversa);
			return pendencias.criar(args);
		}));
		executores.put("central_pendencias", executor((conversa, entrada) -> {
			var args = vincular("central_pendencias", opcionais("status", "ate"), entrada);
			conferir(conversa);
			return pendencias.listar(args);
		}));
		executores.put("central_pendencia_concluir", executor((conversa, entrada) -> {
			var args = vincular("central_pendencia_concluir", opcionais("id"), entrada);
			conferir(conversa);
			return pendencias.mudar(args.get("id"), "concluir");
		}));
		executores.put("central_pendencia_reabrir", executor((conversa, entrada) -> {
			var args = vincular("central_pendencia_reabrir", opcionais("id"), entrada);
			conferir(conversa);
			return pendencias.mudar(args.get("id"), "reabrir");
		}));
		consulta("central_contas", "/contas-orcamento", "competencia");
		soCampos("central_conta_ajustar", contas::ajustar);
		soCampos("central_conta_encerrar", contas::encerrar);
		comId("central_lancamento_editar", edicoes::editarLancamento);
		executores.put("central_lancamento_excluir", executor((conversa, entrada) -> {
			var args = vincular("central_lancamento_excluir", opcionais("id"), entrada);
			conferir(conversa);
			return edicoes.excluirLancamento(args.get("id"));
		}));
		comId("central_pendencia_editar", edicoes::editarPendencia);
		soCampos("central_conta_criar", edicoes::criarConta);
		comId("central_compra_comprar", edicoes::comprar);
		soCampos("central_movimentacao_lancar", investimentos::lancar);
		executores.put("central_movimentacoes", executor((conversa, entrada) -> {
			var args = vincular("central_movimentacoes", opcionais("ativo", "desde", "ate", "tipo", "limite"), entrada);
			conferir(conversa);
			return investimentos.consultar(args);
		}));
		comId("central_movimentacao_editar", investimentos::editar);
		executores.put("central_movimentacao_excluir", executor((conversa, entrada) -> {
			var args = vincular("central_movimentacao_excluir", opcionais("id"), entrada);
			conferir(conversa);
			return investimentos.excluir(args.get("id"));
		}));
		soCampos("central_saldo_manual", investimentos::saldoManual);
		soCampos("central_snapshot", investimentos::snapshot);
		executores.put("central_simular_aporte", executor((conversa, entrada) -> {
			var args = vincular("central_simular_aporte", opcionais("valor"), entrada);
			conferir(conversa);
			return investimentos.simularAporte(args.get("valor"));
		}));
		executores.put("central_independencia", executor((conversa, entrada) -> {
			vincular("central_independencia", List.of(), entrada);
			conferir(conversa);
			return investimentos.independencia();
		}));
	}
}
