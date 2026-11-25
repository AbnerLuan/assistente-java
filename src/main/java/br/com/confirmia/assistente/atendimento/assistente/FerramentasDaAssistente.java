package br.com.confirmia.assistente.atendimento.assistente;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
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
import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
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

	private static final List<String> NIVEIS_QUE_LEEM = List.of("ver", "editar");
	private static final String FUNCAO_DO_TEXTO_DO_CLIENTE = "atendimento_conversas";

	/** Permissão por ferramenta (D11): além de atendimento_assistente, a função de quem normalmente lê aquele dado. */
	private static final Map<String, String> FUNCAO_DA_FERRAMENTA = Map.of("mensagens_conversa", "atendimento_conversas", "buscar_logs", "logs",
			"situacao_integracao", "atendimento_integracao", "config_numero", "atendimento_integracao");

	/** O resultado para o modelo: o texto do envelope e se é erro. */
	public record Resultado(String texto, boolean erro) {
	}

	private final MascaraDaAssistente mascara;
	private final boolean noTeste;
	private final List<FerramentaDaAssistente> registro = new ArrayList<>();
	private final Map<String, Function<Map<String, Object>, Object>> trocadas = new ConcurrentHashMap<>();
	private final FerramentaLerDocumento lerDocumento;
	private final ClienteDaInstalacao instalacao;

	FerramentasDaAssistente(JdbcClient jdbc, Clock relogio, MascaraDaAssistente mascara, PromptDaAssistente prompt, IntegracaoDoPainel integracao,
			Environment ambiente, ClienteDaInstalacao instalacao) {
		this.mascara = mascara;
		this.instalacao = instalacao;
		this.noTeste = ambiente.acceptsProfiles(Profiles.of("test"));
		this.lerDocumento = new FerramentaLerDocumento(prompt, mascara);
		registro.add(new FerramentaBuscarLogs(jdbc, relogio, mascara));
		registro.add(new FerramentaEstadoNumeros(jdbc));
		registro.add(new FerramentaSituacaoIntegracao(integracao));
		registro.add(new FerramentaPedidosRecentes(jdbc, relogio, mascara));
		registro.add(new FerramentaConfigNumero(jdbc, mascara));
		registro.add(new FerramentaMensagensConversa(jdbc, mascara));
		registro.add(lerDocumento);
	}

	// --- permissão (D11) ---

	private static boolean temFuncao(Map<String, String> permissoes, String funcao) {
		String nivel = permissoes == null ? null : permissoes.get(funcao);
		return nivel != null && NIVEIS_QUE_LEEM.contains(nivel);
	}

	/** {@code permissoes}: {função: nível} de quem pergunta; nulo ou vazio não dá nenhuma função além das livres. */
	public boolean ferramentaPermitida(String nome, Map<String, String> permissoes) {
		String funcao = FUNCAO_DA_FERRAMENTA.get(nome);
		return (funcao == null || temFuncao(permissoes, funcao)) && doClienteDaFerramenta(nome);
	}

	/** {@code buscar_logs} lê o log do servidor, que mistura clientes (F2b, D11): só quem pergunta no cliente da instalação a tem. */
	private boolean doClienteDaFerramenta(String nome) {
		return !"buscar_logs".equals(nome) || ContextoDoCliente.atual().filter(instalacao.id()::equals).isPresent();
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
		for (FerramentaDaAssistente f : registro) {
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
		FerramentaDaAssistente ferramenta = null;
		for (FerramentaDaAssistente f : registro) {
			if (f.nome().equals(nome)) {
				ferramenta = f;
			}
		}
		if (ferramenta == null) {
			return new Resultado(mascara.serializarSaida("desconhecida", Map.of("erro", "ferramenta desconhecida")), true);
		}
		if (!doClienteDaFerramenta(nome) || (!todas && !ferramentaPermitida(nome, permissoes))) {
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
			Object dados = trocadas.getOrDefault(nome, ferramenta::executar).apply((Map<String, Object>) mapa);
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

	/** Package-private: o corte de 80.000 só se vê aqui (o envelope corta a saída inteira em 60.000). */
	Object lerDocumento(Map<String, Object> args) {
		return lerDocumento.executar(args);
	}
}
