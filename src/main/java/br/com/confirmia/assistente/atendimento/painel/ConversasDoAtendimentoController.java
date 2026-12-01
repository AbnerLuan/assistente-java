package br.com.confirmia.assistente.atendimento.painel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EsperandoAEquipe;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.banco.SqlPortavel;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As rotas da conversa do atendimento para o painel (rotas.py:111-338): lista, detalhe, mensagens, estado, envio pela conversa e
 * imagem. A ordem das validações é a do FastAPI: o 422 de caminho, query e corpo (numa lista só), depois o 404 da conversa, por
 * último as regras do handler. Toda consulta filtra por {@code conversa_id} ou {@code numero_id} (garantia 3).
 */
@RestController
@NoPerfilAtendimento
class ConversasDoAtendimentoController {

	private static final String ROTA = "/api/atendimento/conversas";
	private static final String ROTA_ID = ROTA + "/{conversa_id}";
	private static final int LIMITE_BUSCA = 100;
	private static final long MAIOR_ID = Long.MAX_VALUE;
	private static final Pattern BRASIL = Pattern.compile("(55)?([1-9][0-9])(9[0-9]{8}|[0-9]{8})");
	private static final Pattern PONTUACAO_DE_TELEFONE = Pattern.compile("[0-9\\s+().-]+");
	private static final Logger log = LoggerFactory.getLogger(ConversasDoAtendimentoController.class);

	private final ConsultaDoPainel consulta;
	private final EstadoDaConversa estado;
	private final EnvioPeloPainel envio;
	private final ImagemDaMensagem imagem;
	private final RepositorioDeNumeros numeros;

	ConversasDoAtendimentoController(ConsultaDoPainel consulta, EstadoDaConversa estado, EnvioPeloPainel envio,
			ImagemDaMensagem imagem, RepositorioDeNumeros numeros) {
		this.consulta = consulta;
		this.estado = estado;
		this.envio = envio;
		this.imagem = imagem;
		this.numeros = numeros;
	}

	private static String escaparLike(String termo) {
		return termo.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	/**
	 * Os dígitos do que foi digitado, se for só número de telefone (dígitos, espaço, {@code + ( ) - .}); senão vazio. Um número brasileiro completo (DDD, 9 e oito dígitos, ou DDD e
	 * oito dígitos, com ou sem o 55) também vem na outra forma: o jid de um contato antigo não tem o 9 depois do DDD, e "(85) 98466-2609" tem de achar 558584662609.
	 */
	static java.util.List<String> variantesDoTelefone(String termo) {
		if (!PONTUACAO_DE_TELEFONE.matcher(termo).matches()) {
			return java.util.List.of();
		}
		String digitos = termo.replaceAll("[^0-9]", "");
		if (digitos.isEmpty()) {
			return java.util.List.of();
		}
		var m = BRASIL.matcher(digitos);
		if (!m.matches()) {
			return java.util.List.of(digitos);
		}
		String pais = m.group(1) == null ? "" : m.group(1);
		String ddd = m.group(2);
		String resto = m.group(3);
		String outra = resto.length() == 9 ? pais + ddd + resto.substring(1) : pais + ddd + "9" + resto;
		return java.util.List.of(digitos, outra);
	}

	private static @Nullable String ultimoValor(HttpServletRequest requisicao, String nome) {
		String[] valores = requisicao.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : valores[valores.length - 1];
	}

	// --- lista ---

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "ver")
	List<Map<String, Object>> listar(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, MAIOR_ID);
		String estadoPedido = ultimoValor(requisicao, "estado");
		if (estadoPedido != null && !ModelosDoPainel.ESTADOS.contains(estadoPedido) && !"aguardando".equals(estadoPedido)) {
			erros.adicionar(Pydantic.loc("query", "estado", "literal['ia','humano','silenciada']"), "Input should be 'ia', 'humano' or 'silenciada'");
			erros.adicionar(Pydantic.loc("query", "estado", "literal['aguardando']"), "Input should be 'aguardando'");
		}
		String busca = ultimoValor(requisicao, "busca");
		if (busca != null && busca.codePointCount(0, busca.length()) > LIMITE_BUSCA) {
			erros.adicionar(Pydantic.loc("query", "busca"), "String should have at most " + LIMITE_BUSCA + " characters");
		}
		Long limiteLido = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		Long antesDe = Pydantic.inteiroDaConsulta(requisicao, erros, "antes_de", 1, MAIOR_ID);
		erros.lancarSeHouver();
		int limite = limiteLido == null ? 50 : limiteLido.intValue();

		var filtros = new ArrayList<String>();
		var params = new ArrayList<Object>();
		if (numeroId != null) {
			filtros.add("c.numero_id = ?");
			params.add(numeroId);
		}
		if ("aguardando".equals(estadoPedido)) {
			// Spec 39 D1: humano com espera (mesma regra do contador do menu)
			filtros.add(EsperandoAEquipe.condicao("a", "c"));
		}
		else if (estadoPedido != null) {
			filtros.add("a.estado = ?");
			params.add(estadoPedido);
		}
		String termo = busca == null ? "" : br.com.confirmia.assistente.base.texto.PythonTexto.strip(busca);
		if (!termo.isEmpty()) {
			// "(85) 8466" acha o jid 5585...: só dígitos e pontuação de telefone no termo; com letra, o jid segue sendo comparado como veio
			var variantes = variantesDoTelefone(termo);
			filtros.add("(" + SqlPortavel.semAcento("coalesce(c.apelido, '')") + " LIKE " + SqlPortavel.contemSemAcento("?")
					+ " ESCAPE '\\' OR c.jid ILIKE ? ESCAPE '\\'" + " OR c.jid LIKE ?".repeat(variantes.size()) + ")");
			params.add(termo);
			params.add("%" + escaparLike(termo) + "%");
			for (String variante : variantes) {
				params.add("%" + variante + "%");
			}
		}
		if (antesDe != null) {
			filtros.add("(coalesce(c.ultima_mensagem_em, c.criada_em), c.id) < "
					+ "(SELECT coalesce(ultima_mensagem_em, criada_em), id FROM conversa WHERE id = ?)");
			params.add(antesDe);
		}
		String onde = filtros.isEmpty() ? "" : " WHERE " + String.join(" AND ", filtros);
		params.add(limite);
		var linhas = consulta.varios(ConsultaDoPainel.SELECT_CONVERSA + onde
				+ " ORDER BY coalesce(c.ultima_mensagem_em, c.criada_em) DESC, c.id DESC LIMIT ?", params.toArray());
		var saida = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			saida.add(consulta.saida(linha));
		}
		// U17: a marca de não lida é da pessoa (usuário do cliente); a equipe vê tudo como lido
		var naoLidas = consulta.naoLidas(usuarioDoCliente(requisicao), saida.stream().map(ConversasDoAtendimentoController::idDaConversa).toList());
		for (var linha : saida) {
			linha.put("nao_lida", naoLidas.contains(idDaConversa(linha)));
		}
		return saida;
	}

	/** O id de uma linha da lista; toda linha de conversa tem {@code conversa_id}. */
	private static long idDaConversa(Map<String, Object> linha) {
		return ((Number) Objects.requireNonNull(linha.get("conversa_id"))).longValue();
	}

	/** O usuário do cliente que fez o pedido; {@code null} para a equipe (inclusive "ver como") e para o dono do painel, que não têm marca de leitura (U17, D3). */
	private static @Nullable Long usuarioDoCliente(HttpServletRequest requisicao) {
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		return sessao == null || sessao.equipe() != null ? null : sessao.usuarioId();
	}

	// --- detalhe e mensagens ---

	@GetMapping(ROTA_ID)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "ver")
	Map<String, Object> obter(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		Long limiteLido = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 500);
		erros.lancarSeHouver();
		int limite = limiteLido == null ? 100 : limiteLido.intValue();
		var detalhe = consulta.detalhe(id, limite).orElseThrow(() -> new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA));
		// U17, D2: abrir a conversa a marca como lida até a última mensagem mostrada, só para quem é usuário do cliente. Falhar ao marcar não derruba a leitura.
		Long usuario = usuarioDoCliente(requisicao);
		if (usuario != null) {
			try {
				var mostradas = (List<?>) Objects.requireNonNull(detalhe.get("mensagens"));
				long ate = mostradas.isEmpty() ? 0 : ((Number) Objects.requireNonNull(((Map<?, ?>) mostradas.getLast()).get("id"))).longValue();
				consulta.marcarLida(usuario, id, ate);
			}
			catch (RuntimeException falha) {
				log.warn("Não consegui marcar a conversa {} como lida: {}", id, falha.getClass().getSimpleName());
			}
		}
		detalhe.put("nao_lida", false);
		return detalhe;
	}

	@GetMapping(ROTA_ID + "/mensagens")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "ver")
	Map<String, Object> mensagens(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		Long antesDe = Pydantic.inteiroDaConsulta(requisicao, erros, "antes_de", 1, MAIOR_ID);
		Long limiteLido = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		erros.lancarSeHouver();
		int limite = limiteLido == null ? 100 : limiteLido.intValue();
		existente(id);
		var linhas = consulta.paginaDeMensagens(id, antesDe, limite);
		var saida = new ArrayList<Map<String, Object>>();
		for (int i = linhas.size() - 1; i >= 0; i--) {
			saida.add(consulta.mensagemSaida(linhas.get(i)));
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("mensagens", saida);
		corpo.put("proximo", linhas.size() == limite ? linhas.getLast().get("id") : null);
		return corpo;
	}

	private Map<String, Object> existente(long id) {
		return consulta.conversa(id).orElseThrow(() -> new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA));
	}

	// --- estado ---

	@PostMapping(ROTA_ID + "/estado")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> mudarEstado(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		String novo = ModelosDoPainel.lerEstadoIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		try {
			estado.mudarEstado(id, novo, "painel");
		}
		catch (NoSuchElementException semConversa) {
			throw new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA);
		}
		catch (EstadoDaConversa.EstadoRecusado recusado) {
			throw new ErroHttp(422, recusado.getMessage());
		}
		return existente(id);
	}

	// --- envio pela conversa (spec 25) ---

	@PostMapping(ROTA_ID + "/mensagens")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_envio", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> enviar(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		var corpo = ModelosDoPainel.lerMensagemIn(Pydantic.corpoJson(requisicao, erros, false), erros);
		erros.lancarSeHouver();
		String texto;
		String chave;
		try {
			texto = EnvioNaConversa.validarTexto(corpo.texto());
			chave = EnvioNaConversa.validarChave(corpo.chave());
		}
		catch (IllegalArgumentException invalido) {
			throw new ErroHttp(422, invalido.getMessage());
		}
		ConversaDoModulo conversa = consulta.conversaParaEnvio(id);
		Numero numero = conversa == null ? null : numeros.achar(conversa.numeroId()).orElse(null);
		if (conversa == null || numero == null) {
			throw new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA);
		}
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		Long usuarioId = sessao == null ? null : sessao.usuarioId();
		String login = usuarioId == null || sessao.login() == null ? Sessao.LOGIN_MASTER : sessao.login();
		EnvioPeloPainel.ResultadoPainel resultado;
		try {
			resultado = envio.enviarPeloPainel(conversa, numero, texto, chave, usuarioId, login);
		}
		catch (EnvioNaConversa.Recusa recusa) {
			// O detail é só o código (STATUS): nunca o texto, o token ou a resposta da Evolution
			throw new ErroHttp(EnvioNaConversa.STATUS.get(recusa.codigo()), recusa.codigo());
		}
		Map<String, Object> mensagem = resultado.mensagemId() == null ? null
				: consulta.mensagem(id, resultado.mensagemId()).orElse(null);
		int status = "incerto".equals(resultado.estado()) ? 202 : resultado.repetido() ? 200 : 201;
		var saida = new LinkedHashMap<String, Object>();
		saida.put("chave", chave);
		saida.put("estado", resultado.estado());
		saida.put("mensagem", mensagem);
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	// --- imagem (spec 25) ---

	@GetMapping(ROTA_ID + "/mensagens/{mensagem_id}/imagem")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "ver")
	ResponseEntity<byte[]> imagem(@PathVariable("conversa_id") String conversaBruto,
			@PathVariable("mensagem_id") String mensagemBruto) {
		var erros = new Erros();
		Long conversaId = Pydantic.inteiroDoCaminho(erros, "conversa_id", conversaBruto, 1, MAIOR_ID);
		Long mensagemId = Pydantic.inteiroDoCaminho(erros, "mensagem_id", mensagemBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		return imagem.imagem(conversaId, mensagemId);
	}
}
