package br.com.confirmia.assistente.atendimento;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.nucleo.JsonDoPythonLido;
import br.com.confirmia.assistente.nucleo.Monotonico;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.nucleo.PrazoTotal;

/**
 * O transporte gateway (contrato v2, gateway.py:685-903): o pedido cifrado em {@code POST {URL}/integracao} com o Bearer do {@code /auth},
 * o recibo e, depois, a decisão pelo callback ({@link EsperasDoGateway}). A mesma assinatura e o mesmo {@link Resultado} do síncrono. Nunca
 * lança (a não ser {@link CancellationException}, o cancelamento da tarefa). Garantia 5: client id, secret, chave, token de retorno e o
 * Bearer nunca vão a log, resposta, banco nem mensagem de erro; o texto de fora passa por {@link #semSegredo}.
 */
@Component("clienteDaIntegracao")
@NoPerfilAtendimento
public class ClienteDoGateway {

	private static final Logger log = LoggerFactory.getLogger(ClienteDoGateway.class);
	static final List<String> ESPERAM_RETORNO = List.of("ENVIADA_IA", "RECEBIDA", "ENVIADA", "AGUARDANDO_AUTENTICACAO", "AUTENTICADO");
	static final List<String> FALHAS = List.of("FALHA_IA", "FALHA_ENVIO");
	static final List<String> STATUS_RECIBO;
	static final List<String> CONCLUIDOS = List.of("CONCLUIDO", "ENVIADA");
	/** Recibo que não é falha: a conversa passa ao colaborador sem mensagem ao cliente (motivo do sistema). */
	static final Map<String, String> SILENCIOSOS = Map.of("NAO_ASSOCIADO", "nao_associado", "FALHA_CADASTRO", "falha_cadastro");
	static final int LIMITE_MENSAGEM_ID = 200;
	private static final Pattern NOME_DE_CAMPO = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,39}");
	private static final Pattern VALOR_DE_STATUS = Pattern.compile("[A-Z_]{1,40}");

	static {
		var recibo = new ArrayList<>(ESPERAM_RETORNO);
		recibo.addAll(List.of("NAO_ASSOCIADO", "FALHA_CADASTRO"));
		recibo.addAll(FALHAS);
		STATUS_RECIBO = List.copyOf(recibo);
	}

	/** O {@code _Falha}: código (auth_*, http_4xx, ...) e status HTTP. */
	public static class Falha extends RuntimeException {

		private final String codigo;
		private final Integer httpStatus;

		public Falha(String codigo, Integer httpStatus) {
			super(codigo, null, false, false);
			this.codigo = codigo;
			this.httpStatus = httpStatus;
		}

		public String codigo() {
			return codigo;
		}

		public Integer httpStatus() {
			return httpStatus;
		}
	}

	/** O Resultado em construção (a thread do pedido escreve; quem chama lê depois do prazo, com a thread talvez ainda saindo). */
	private static final class Acumulado {

		volatile String acao;
		volatile List<String> mensagens;
		volatile String motivo;
		volatile String mensagemCliente;
		volatile String erro;
		volatile Integer httpStatus;
		volatile String detalhe;
		volatile String gatewayMensagemId;
		volatile String gatewayStatus;
		volatile String aceitoEm;
		volatile String retornoEm;
		volatile boolean silenciosa;

		Resultado pronto(int duracaoMs) {
			return new Resultado(acao, mensagens, motivo, mensagemCliente, erro, httpStatus, duracaoMs, detalhe, "gateway", gatewayMensagemId,
					gatewayStatus, aceitoEm, retornoEm, silenciosa);
		}
	}

	private final ConfigDaEmpresa config;
	private final HttpDaEmpresa http;
	private final PrazosDaEmpresa prazos;
	private final EsperaDaNovaTentativa espera;
	private final TokenDoGateway tokens;
	private final EsperasDoGateway esperas;
	private final JdbcClient jdbc;
	private final Monotonico monotonico;
	private final Clock relogio;

	ClienteDoGateway(ConfigDaEmpresa config, HttpDaEmpresa http, PrazosDaEmpresa prazos, EsperaDaNovaTentativa espera, TokenDoGateway tokens,
			EsperasDoGateway esperas, JdbcClient jdbc, Monotonico monotonico, Clock relogio) {
		this.config = config;
		this.http = http;
		this.prazos = prazos;
		this.espera = espera;
		this.tokens = tokens;
		this.esperas = esperas;
		this.jdbc = jdbc;
		this.monotonico = monotonico;
		this.relogio = relogio;
	}

	// --- segredos ---

	private List<String> segredos() {
		var todos = new ArrayList<String>();
		todos.add(config.clientId());
		todos.add(config.clientSecret());
		todos.add(config.chaveB64());
		todos.add(config.retornoToken());
		todos.addAll(tokens.segredos());
		return MascaraDeSegredos.ordenar(todos);
	}

	/** O texto sem as credenciais do gateway, o token de retorno e o Bearer, inteiros ou em pedaço (garantia 5). */
	public String semSegredo(String texto) {
		return MascaraDeSegredos.semSegredo(texto, segredos());
	}

	/** Só o valor inteiro de cada segredo: o texto que vai ao cliente não pode ser picotado por um trecho comum com uma credencial. */
	public String semSegredoInteiro(String texto) {
		return MascaraDeSegredos.semSegredoInteiro(texto, segredos());
	}

	/** Texto (ou lista de textos) vindo do gateway, mascarado; o resto passa como veio (a validação do contrato recusa depois). */
	Object limpo(Object valor, boolean aoCliente) {
		if (valor instanceof String texto && ContratoDaResposta.textoGravavel(texto)) {
			return aoCliente ? semSegredoInteiro(texto) : semSegredo(texto);
		}
		if (valor instanceof List<?> itens) {
			var lista = new ArrayList<Object>();
			for (Object v : itens) {
				lista.add(v instanceof String ? limpo(v, aoCliente) : v);
			}
			return lista;
		}
		return valor;
	}

	// --- envio ---

	private static Falha falhaHttp(int status) {
		if (status >= 400 && status <= 499) {
			return new Falha("http_4xx", status);
		}
		if (status >= 500 && status <= 599) {
			return new Falha("http_5xx", status);
		}
		return new Falha("http_inesperado", status);
	}

	/**
	 * POST /integracao com o Bearer. 401: renova o token e repete uma vez; ConnectError: 5 s e repete uma vez. O mesmo idPedido (e o mesmo
	 * corpo cifrado) nas repetições.
	 */
	private HttpDaEmpresa.Resposta postar(Map<String, Object> envelope, String tokenInicial, HttpDaEmpresa.Cancelavel cancelavel)
			throws InterruptedException {
		return postar(envelope, tokenInicial, cancelavel, true);
	}

	/** {@code renovar=false} (o teste do painel): o 401 volta como resposta, sem novo login. */
	private HttpDaEmpresa.Resposta postar(Map<String, Object> envelope, String tokenInicial, HttpDaEmpresa.Cancelavel cancelavel,
			boolean renovar) throws InterruptedException {
		String corpo = JsonDoPythonLido.dumps(Map.of("payload", CifraDoGateway.cifrar(envelope, config.chave())), true);
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		String url = config.gatewayUrl() + "/integracao";
		String token = tokenInicial;
		boolean renovou = false;
		boolean conectouDeNovo = false;
		while (true) {
			var cabecalhos = new LinkedHashMap<String, String>();
			cabecalhos.put("Content-Type", "application/json");
			cabecalhos.put("Authorization", "Bearer " + token);
			HttpDaEmpresa.Resposta resposta;
			try {
				resposta = http.postarComPrazo(url, bytes, cabecalhos, prazos.conexao(), prazos.leituraGateway(), prazos.integracao(), cancelavel);
			}
			catch (HttpDaEmpresa.CorpoGrande grande) {
				throw new Falha("resposta_grande", 200);
			}
			catch (IOException falhaDeRede) {
				var tipo = HttpDaEmpresa.classificar(falhaDeRede);
				if (tipo == HttpDaEmpresa.Falha.CONNECT_ERROR) {
					if (conectouDeNovo) {
						throw new Falha("conexao", null);
					}
					conectouDeNovo = true;
					espera.esperar(ClienteDoEndpoint.ESPERA_NOVA_TENTATIVA);
					continue;
				}
				if (tipo == HttpDaEmpresa.Falha.CONNECT_TIMEOUT) {
					throw new Falha("conexao", null);
				}
				throw new Falha(tipo == HttpDaEmpresa.Falha.TIMEOUT ? "timeout" : "conexao", null);
			}
			if (renovar && resposta.status() == 401 && !renovou) {
				renovou = true;
				tokens.invalidar(token);
				token = tokens.obterToken(cancelavel);
				continue;
			}
			return resposta;
		}
	}

	private static String campos(Map<String, Object> dados) {
		return dados.keySet().stream().filter(c -> NOME_DE_CAMPO.matcher(c).matches()).sorted().limit(10).reduce((a, b) -> a + "," + b)
			.orElse("-");
	}

	private Falha reciboInvalido(String idPedido, String motivo, Object dados) {
		String campos = dados instanceof Map<?, ?> m ? campos(chaves(m)) : "-";
		String legivel = EsperasDoGateway.idLegivel(idPedido);
		log.warn("Gateway da empresa: recibo fora do contrato no pedido {}: {} (campos: {})", legivel != null ? legivel : "-", motivo, campos);
		return new Falha("recibo_invalido", 200);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> chaves(Map<?, ?> m) {
		var copia = new LinkedHashMap<String, Object>();
		for (Object k : m.keySet()) {
			if (k instanceof String s) {
				copia.put(s, null);
			}
		}
		return copia;
	}

	String motivoDoRecibo(Map<String, Object> recibo, String idPedido) {
		Object status = recibo.get("status");
		if (!(status instanceof String s && STATUS_RECIBO.contains(s))) {
			if (status instanceof String s && VALOR_DE_STATUS.matcher(s).matches()) {
				return "status " + s + " não é de recibo";
			}
			return "status ausente ou fora do padrão";
		}
		Object mensagemId = recibo.get("mensagemId");
		if (!(mensagemId instanceof String id) || id.isEmpty()) {
			return "mensagemId ausente ou vazio";
		}
		if (id.codePointCount(0, id.length()) > LIMITE_MENSAGEM_ID || !ContratoDaResposta.textoGravavel(id)) {
			return "mensagemId fora do limite";
		}
		Object doRecibo = recibo.containsKey("idPedido") ? recibo.get("idPedido") : idPedido;
		if (!idPedido.equals(doRecibo)) {
			return "idPedido diferente do enviado";
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	Map<String, Object> lerRecibo(byte[] corpo, String idPedido) {
		Object envelope;
		try {
			envelope = JsonDoPythonLido.lerBytes(corpo);
		}
		catch (RuntimeException | StackOverflowError invalido) {
			throw reciboInvalido(idPedido, "corpo não é JSON", null);
		}
		if (!(envelope instanceof Map<?, ?> mapa) || !(mapa.get("payload") instanceof String)) {
			throw reciboInvalido(idPedido, "corpo sem o campo payload em texto", envelope);
		}
		Map<String, Object> recibo;
		try {
			recibo = CifraDoGateway.decifrar((String) mapa.get("payload"), config.chave());
		}
		catch (CifraDoGateway.ErroCifra invalida) {
			throw new Falha("cifra_invalida", 200);
		}
		String motivo = motivoDoRecibo(recibo, idPedido);
		if (motivo != null) {
			throw reciboInvalido(idPedido, motivo, recibo);
		}
		return recibo;
	}

	/** O retorno no Resultado da v1: FALHA_IA/FALHA_ENVIO viram falha; CONCLUIDO/ENVIADA, conferidos pelo contrato. */
	private void aplicarRetorno(Acumulado r, Map<String, Object> dados, String idPedido) {
		Object status = dados.get("status");
		if (status instanceof String s && FALHAS.contains(s)) {
			r.erro = "falha_ia";
			r.motivo = ContratoDaResposta.motivo(limpo(dados.get("motivo"), false));
			return;
		}
		if (!(status instanceof String s && CONCLUIDOS.contains(s))) {
			r.erro = "fora_do_contrato";
			// O status só entra no detalhe quando tem forma de código (nunca conteúdo livre da empresa)
			String veio = status instanceof String s && VALOR_DE_STATUS.matcher(s).matches() ? " (veio " + s + ")" : "";
			r.detalhe = "o campo status do retorno precisa ser CONCLUIDO, ENVIADA, FALHA_IA ou FALHA_ENVIO" + veio;
			return;
		}
		var decisao = new LinkedHashMap<String, Object>();
		decisao.put("pedido_id", idPedido);
		decisao.put("acao", dados.get("acao"));
		// O que vai ao cliente: só o segredo inteiro sai; o motivo é interno, por pedaço
		decisao.put("mensagens", limpo(dados.get("mensagens"), true));
		decisao.put("motivo", limpo(dados.get("motivo"), false));
		decisao.put("mensagem_cliente", limpo(dados.get("mensagemCliente"), true));
		Resultado validado = ContratoDaResposta.validar(decisao, idPedido);
		r.acao = validado.acao();
		r.mensagens = validado.mensagens();
		r.motivo = validado.motivo();
		r.mensagemCliente = validado.mensagemCliente();
		r.erro = validado.erro();
		r.detalhe = validado.detalhe();
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	/** O corpo do pedido já enviado, o recibo e a espera do retorno: o que roda sob o prazo total. */
	private void executar(Acumulado r, Map<String, Object> envelope, EsperasDoGateway.Espera espera, AtomicReference<String> fase,
			HttpDaEmpresa.Cancelavel cancelavel, boolean silenciosos) throws InterruptedException {
		String idPedido = (String) envelope.get("idPedido");
		fase.set("auth");
		String token = tokens.obterToken(cancelavel);
		fase.set("envio");
		HttpDaEmpresa.Resposta resposta = postar(envelope, token, cancelavel);
		// Daqui em diante, sem conexão aberta: a espera é só o futuro
		r.httpStatus = resposta.status();
		if (resposta.status() != 200) {
			throw falhaHttp(resposta.status());
		}
		Map<String, Object> recibo = lerRecibo(resposta.corpo(), idPedido);
		String status = (String) recibo.get("status");
		String mensagemId = (String) recibo.get("mensagemId");
		esperas.aplicarRecibo(espera, idPedido, mensagemId, ESPERAM_RETORNO.contains(status));
		r.gatewayStatus = status;
		r.gatewayMensagemId = semSegredo(mensagemId);
		r.aceitoEm = agora();
		if (SILENCIOSOS.containsKey(status) && !silenciosos) {
			// Comando (spec 27): só o gateway_status volta; quem chama decide
			return;
		}
		if (SILENCIOSOS.containsKey(status)) {
			r.acao = "transferir";
			r.motivo = SILENCIOSOS.get(status);
			r.silenciosa = true;
			return;
		}
		if (FALHAS.contains(status)) {
			r.erro = "falha_ia";
			r.motivo = ContratoDaResposta.motivo(limpo(recibo.get("motivo"), false));
			return;
		}
		fase.set("retorno");
		Map<String, Object> dados;
		try {
			dados = espera.futuro().get();
		}
		catch (ExecutionException inesperada) {
			throw new IllegalStateException("espera do retorno falhou");
		}
		r.retornoEm = agora();
		aplicarRetorno(r, dados, idPedido);
	}

	private String jidDaConversa(long conversaId) {
		return jdbc.sql("SELECT jid FROM conversa WHERE id = ?").param(conversaId).query(String.class).optional().orElse(null);
	}

	public Resultado chamar(Map<String, Object> pedido, long conversaId) {
		return chamar(pedido, conversaId, null);
	}

	/** Envia o pedido, recebe o recibo e espera o retorno até o prazo total (5 min). */
	public Resultado chamar(Map<String, Object> pedido, long conversaId, Duration prazo) {
		long inicio = monotonico.nanos();
		Duration prazoTotal = prazo == null ? prazos.total() : prazo;
		Object idPedido = pedido.get("pedido_id");
		EsperasDoGateway.Espera esperaDoPedido = null;
		Acumulado r = new Acumulado();
		try {
			Map<String, Object> envelope = EnvelopeDoGateway.montar(pedido);
			Object colaborador = envelope.get("numeroColaborador");
			if (colaborador == null || colaborador.equals("")) {
				r.erro = "sem_numero_colaborador";
			}
			else {
				// Antes do POST: o retorno pode chegar antes do recibo
				var ids = new java.util.HashMap<String, String>();
				ids.put("conversaId", String.valueOf(envelope.get("conversaId")));
				ids.put("numeroRemetente", String.valueOf(envelope.get("numeroRemetente")));
				ids.put("numeroColaborador", String.valueOf(colaborador));
				ids.put("jid", jidDaConversa(conversaId));
				esperaDoPedido = esperas.registrar((String) idPedido, conversaId, ids);
				esperar(r, envelope, esperaDoPedido, prazoTotal, true);
			}
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception erro) {
			// Só o tipo: a mensagem de uma exceção qualquer pode carregar a URL ou um cabeçalho
			log.error("Gateway da empresa: falha inesperada no pedido {} ({})", idPedido, erro.getClass().getSimpleName());
			r = new Acumulado();
			r.erro = "interno";
		}
		finally {
			if (esperaDoPedido != null) {
				esperas.soltar((String) idPedido, esperaDoPedido);
			}
		}
		int duracao = (int) Math.rint((monotonico.nanos() - inicio) / 1e6);
		Resultado resultado = r.pronto(duracao);
		// O detalhe é sempre um texto fixo nosso (ContratoDaResposta), nunca conteúdo vindo da empresa
		log.info("Gateway da empresa ({}): pedido {}, conversa {}, modo {}, HTTP {}, {} ms, recibo {}, {}{}",
				LeituraDaConfigDaEmpresa.host(config.gatewayUrl()), idPedido, conversaId, pedido.get("modo"),
				resultado.httpStatus() == null ? "None" : resultado.httpStatus(), duracao,
				resultado.gatewayStatus() == null ? "-" : resultado.gatewayStatus(), resultado.acao() != null ? resultado.acao() : resultado.erro(),
				resultado.erro() != null && resultado.detalhe() != null ? " (" + resultado.detalhe() + ")" : "");
		return resultado;
	}

	/** Sob o prazo total: estourar dá o erro da fase (auth_timeout, timeout ou sem_retorno). */
	private void esperar(Acumulado r, Map<String, Object> envelope, EsperasDoGateway.Espera esperaDoPedido, Duration prazoTotal,
			boolean silenciosos) throws Exception {
		var fase = new AtomicReference<>("auth");
		var cancelavel = new HttpDaEmpresa.Cancelavel();
		try {
			PrazoTotal.executar(prazoTotal, () -> {
				try {
					executar(r, envelope, esperaDoPedido, fase, cancelavel, silenciosos);
				}
				catch (InterruptedException interrompida) {
					Thread.currentThread().interrupt();
					throw new CancellationException("pedido à empresa interrompido");
				}
				return null;
			}, cancelavel::cancelar);
		}
		catch (Falha falha) {
			r.erro = falha.codigo();
			if (falha.httpStatus() != null) {
				r.httpStatus = falha.httpStatus();
			}
		}
		catch (TimeoutException estourou) {
			r.erro = switch (fase.get()) {
				case "auth" -> "auth_timeout";
				case "envio" -> "timeout";
				default -> "sem_retorno";
			};
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("pedido à empresa interrompido");
		}
	}

	// --- 13b: comandos do colaborador e teste do painel ---

	/** Prazo, URL de retorno e situação, para o painel (rotas.py:928-952). */
	public String host() {
		return LeituraDaConfigDaEmpresa.host(config.gatewayUrl());
	}

	/**
	 * O comando do colaborador (gateway.py:950-973) pelo mesmo caminho do pedido de cliente: token, POST, recibo e espera do retorno até o
	 * prazo total. NAO_ASSOCIADO/FALHA_CADASTRO voltam só como {@code gateway_status}. Nunca lança (a não ser o cancelamento da thread). O log
	 * não tem telefone, nome nem texto.
	 */
	public Resultado chamarComando(Map<String, Object> envelope) {
		long inicio = monotonico.nanos();
		Object idPedido = envelope.get("idPedido");
		EsperasDoGateway.Espera espera = null;
		Acumulado r = new Acumulado();
		try {
			Object comandos = envelope.get("numeroComandos");
			if (comandos == null || comandos.equals("")) {
				r.erro = "sem_numero_comandos";
			}
			else {
				var ids = new java.util.HashMap<String, String>();
				ids.put("numeroRemetente", String.valueOf(envelope.get("numeroRemetente")));
				ids.put("numeroComandos", String.valueOf(comandos));
				espera = esperas.registrar((String) idPedido, null, ids);
				esperar(r, envelope, espera, prazos.total(), false);
			}
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception erro) {
			log.error("Gateway da empresa: falha inesperada no comando {} ({})", idPedido, erro.getClass().getSimpleName());
			r = new Acumulado();
			r.erro = "interno";
		}
		finally {
			if (espera != null) {
				esperas.soltar((String) idPedido, espera);
			}
		}
		int duracao = (int) Math.rint((monotonico.nanos() - inicio) / 1e6);
		Resultado resultado = r.pronto(duracao);
		log.info("Gateway da empresa ({}): comando {}, HTTP {}, {} ms, recibo {}, {}", host(), idPedido,
				resultado.httpStatus() == null ? "None" : resultado.httpStatus(), duracao,
				resultado.gatewayStatus() == null ? "-" : resultado.gatewayStatus(),
				resultado.acao() != null ? resultado.acao() : resultado.erro() != null ? resultado.erro() : "-");
		return resultado;
	}

	/** O estado do teste do painel; a thread do teste escreve e quem chama lê depois do prazo. */
	private static final class EtapasDoTeste {

		volatile boolean autenticou;
		volatile String erroDeAutenticacao;
		volatile boolean enviou;
		volatile Integer envioHttp;
		volatile String envioStatus;
		volatile String envioMensagemId;
		volatile String erroDeEnvio;
		volatile String retornoSituacao = "nao_aplicavel";
		volatile String retornoStatus;
		volatile String retornoAcao;
		volatile String fase = "auth";
	}

	/**
	 * Login próprio (sem usar nem trocar o token do cache), envelope de teste cifrado em sombra e, com ENVIADA_IA, a espera do retorno até
	 * completar o prazo do teste. Nada em atendimento_pedido nem no WhatsApp (gateway.py:1005-1067).
	 */
	public Map<String, Object> testar(PedidoDeTeste pedidoDeTeste, ExplicacaoDoErro explicacao) {
		Duration prazo = prazos.teste();
		long inicio = monotonico.nanos();
		String idPedido = java.util.UUID.randomUUID().toString();
		var etapas = new EtapasDoTeste();
		var ids = new java.util.HashMap<String, String>();
		ids.put("conversaId", PedidoDeTeste.CONVERSA_DE_TESTE);
		ids.put("numeroRemetente", PedidoDeTeste.REMETENTE_DE_TESTE);
		ids.put("numeroColaborador", PedidoDeTeste.COLABORADOR_DE_TESTE);
		var espera = esperas.registrar(idPedido, PedidoDeTeste.CONVERSA_DE_TESTE, ids);
		var cancelavel = new HttpDaEmpresa.Cancelavel();
		try {
			PrazoTotal.executar(prazo, () -> {
				try {
					rodarOTeste(etapas, espera, idPedido, pedidoDeTeste, cancelavel);
				}
				catch (InterruptedException interrompida) {
					Thread.currentThread().interrupt();
					throw new CancellationException("teste de integração interrompido");
				}
				return null;
			}, cancelavel::cancelar);
		}
		catch (Falha falha) {
			String texto = explicacao.doGateway(falha.codigo(), falha.httpStatus(), prazos.integracao());
			if (etapas.fase.equals("auth")) {
				etapas.erroDeAutenticacao = texto;
			}
			else {
				etapas.erroDeEnvio = texto;
				if (etapas.fase.equals("envio") && falha.httpStatus() != null) {
					etapas.envioHttp = falha.httpStatus();
				}
			}
		}
		catch (TimeoutException estourou) {
			String texto = "o gateway não respondeu em " + ExplicacaoDoErro.g(prazo) + " segundos";
			if (etapas.fase.equals("auth")) {
				etapas.erroDeAutenticacao = texto;
			}
			else if (etapas.fase.equals("envio")) {
				etapas.erroDeEnvio = texto;
			}
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("teste de integração interrompido");
		}
		catch (Exception erro) {
			log.error("Gateway da empresa: falha inesperada no teste de integração ({})", erro.getClass().getSimpleName());
			String texto = "falha inesperada ao chamar o gateway";
			if (etapas.fase.equals("auth")) {
				etapas.erroDeAutenticacao = texto;
			}
			else {
				etapas.erroDeEnvio = texto;
			}
		}
		finally {
			esperas.soltar(idPedido, espera);
		}
		int duracao = (int) Math.rint((monotonico.nanos() - inicio) / 1e6);
		var autenticacao = new LinkedHashMap<String, Object>();
		autenticacao.put("ok", etapas.autenticou);
		autenticacao.put("erro", etapas.erroDeAutenticacao);
		var envio = new LinkedHashMap<String, Object>();
		envio.put("ok", etapas.enviou);
		envio.put("http_status", etapas.envioHttp);
		envio.put("status", etapas.envioStatus);
		envio.put("mensagem_id", etapas.envioMensagemId);
		envio.put("erro", etapas.erroDeEnvio);
		var retorno = new LinkedHashMap<String, Object>();
		retorno.put("situacao", etapas.retornoSituacao);
		retorno.put("status", etapas.retornoStatus);
		retorno.put("acao", etapas.retornoAcao);
		log.info("Gateway da empresa ({}): teste do painel, pedido {}, {} ms, autenticação {}, recibo {}, retorno {}", host(), idPedido,
				duracao, etapas.autenticou ? "ok" : "erro", etapas.envioStatus == null ? "-" : etapas.envioStatus, etapas.retornoSituacao);
		var etapasMapa = new LinkedHashMap<String, Object>();
		etapasMapa.put("autenticacao", autenticacao);
		etapasMapa.put("envio", envio);
		etapasMapa.put("retorno", retorno);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", etapas.autenticou && etapas.enviou);
		saida.put("duracao_ms", duracao);
		saida.put("etapas", etapasMapa);
		return saida;
	}

	private void rodarOTeste(EtapasDoTeste etapas, EsperasDoGateway.Espera espera, String idPedido, PedidoDeTeste pedidoDeTeste,
			HttpDaEmpresa.Cancelavel cancelavel) throws InterruptedException {
		String token = tokens.loginProprio(cancelavel);
		etapas.autenticou = true;
		etapas.fase = "envio";
		HttpDaEmpresa.Resposta resposta = postar(pedidoDeTeste.envelopeDeTeste(idPedido), token, cancelavel, false);
		etapas.envioHttp = resposta.status();
		if (resposta.status() != 200) {
			throw falhaHttp(resposta.status());
		}
		Map<String, Object> recibo = lerRecibo(resposta.corpo(), idPedido);
		String status = (String) recibo.get("status");
		String mensagemId = (String) recibo.get("mensagemId");
		esperas.aplicarRecibo(espera, idPedido, mensagemId, ESPERAM_RETORNO.contains(status));
		etapas.envioStatus = status;
		etapas.envioMensagemId = semSegredo(mensagemId);
		etapas.enviou = true;
		if (!ESPERAM_RETORNO.contains(status)) {
			return;
		}
		etapas.fase = "retorno";
		etapas.retornoSituacao = "nao_chegou";
		Map<String, Object> dados;
		try {
			dados = espera.futuro().get();
		}
		catch (ExecutionException inesperada) {
			throw new IllegalStateException("espera do retorno falhou");
		}
		etapas.retornoSituacao = "recebido";
		Object doRetorno = dados.get("status");
		etapas.retornoStatus = doRetorno instanceof String s && (CONCLUIDOS.contains(s) || FALHAS.contains(s)) ? s : null;
		Object acao = dados.get("acao");
		etapas.retornoAcao = acao instanceof String a && ContratoDaResposta.ACOES.contains(a) ? a : null;
	}
}
