package br.com.confirmia.assistente.atendimento.painel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.banco.SemAcento;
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

	private final ConsultaDoPainel consulta;
	private final EstadoDaConversa estado;
	private final EnvioPeloPainel envio;
	private final ImagemDaMensagem imagem;
	private final JdbcClient jdbc;
	private final RepositorioDeNumeros numeros;

	ConversasDoAtendimentoController(ConsultaDoPainel consulta, EstadoDaConversa estado, EnvioPeloPainel envio,
			ImagemDaMensagem imagem, JdbcClient jdbc, RepositorioDeNumeros numeros) {
		this.consulta = consulta;
		this.estado = estado;
		this.envio = envio;
		this.imagem = imagem;
		this.jdbc = jdbc;
		this.numeros = numeros;
	}

	private static String escaparLike(String termo) {
		return termo.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private static String ultimoValor(HttpServletRequest requisicao, String nome) {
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
			erros.adicionar("literal_error", Pydantic.loc("query", "estado", "literal['ia','humano','silenciada']"),
					"Input should be 'ia', 'humano' or 'silenciada'", estadoPedido);
			erros.adicionar("literal_error", Pydantic.loc("query", "estado", "literal['aguardando']"),
					"Input should be 'aguardando'", estadoPedido);
		}
		String busca = ultimoValor(requisicao, "busca");
		if (busca != null && busca.codePointCount(0, busca.length()) > LIMITE_BUSCA) {
			var ctx = new LinkedHashMap<String, Object>();
			ctx.put("max_length", LIMITE_BUSCA);
			erros.adicionar("string_too_long", Pydantic.loc("query", "busca"),
					"String should have at most " + LIMITE_BUSCA + " characters", busca, ctx);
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
			filtros.add("a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL");
		}
		else if (estadoPedido != null) {
			filtros.add("a.estado = ?");
			params.add(estadoPedido);
		}
		String termo = busca == null ? "" : br.com.confirmia.assistente.base.texto.PythonTexto.strip(busca);
		if (!termo.isEmpty()) {
			filtros.add("(sem_acento(coalesce(c.apelido, '')) LIKE ? ESCAPE '\\' OR c.jid LIKE ? ESCAPE '\\')");
			params.add("%" + escaparLike(SemAcento.de(termo)) + "%");
			params.add("%" + escaparLike(termo) + "%");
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
		return saida;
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
		return consulta.detalhe(id, limite).orElseThrow(() -> new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA));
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
		var corpo = ModelosDoPainel.lerMensagemIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		String texto;
		String chave;
		try {
			texto = EnvioPeloPainel.validarTexto(corpo.texto());
			chave = EnvioPeloPainel.validarChave(corpo.chave());
		}
		catch (IllegalArgumentException invalido) {
			throw new ErroHttp(422, invalido.getMessage());
		}
		ConversaDoModulo conversa = jdbc.sql("SELECT c.id, c.numero_id, c.jid, c.apelido, c.autorizada, c.destino_tipo, "
				+ "c.destino_modulo FROM conversa c JOIN atendimento_conversa a ON a.conversa_id = c.id WHERE c.id = ?")
				.param(id)
				.query((rs, i) -> new ConversaDoModulo(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"),
						rs.getString("apelido"), rs.getInt("autorizada") != 0, rs.getString("destino_tipo"),
						rs.getString("destino_modulo")))
				.optional().orElse(null);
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
		catch (EnvioPeloPainel.Recusa recusa) {
			// O detail é só o código (STATUS): nunca o texto, o token ou a resposta da Evolution
			throw new ErroHttp(EnvioPeloPainel.STATUS.get(recusa.codigo()), recusa.codigo());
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
