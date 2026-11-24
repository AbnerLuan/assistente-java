package br.com.confirmia.assistente.numeros.conexao;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import tools.jackson.databind.JsonNode;

/**
 * A máquina da conexão (numeros.py): o {@code connect} que só sai por {@link #iniciarConexao} (D1 da spec 35 do Python),
 * o QR em memória, o connection.update com último ativo, motivo da queda e conflito 440, e o /qr e o /reconectar do
 * painel. A conversa com a Evolution é do {@link ClienteEvolution}; o estado, do {@link EstadoDasConexoes}.
 */
@Component
public class MaquinaDeConexao {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	private static final Map<String, String> STATUS_DA_EVOLUTION = Map.of("open", "conectado", "connecting",
			"conectando", "close", "desconectado");
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final long SEGUNDO = 1_000_000_000L;
	/** s entre dois connect da mesma instância. */
	private static final long INTERVALO_MINIMO_CONNECT = 60 * SEGUNDO;
	/** s sem connection.update (nem qrcode.updated) para poder chamar o connect. */
	private static final long JANELA_POS_PAREAMENTO = 30 * SEGUNDO;
	/** A Evolution não diz quando o QR vence; o WhatsApp troca o código a cada ~20 s. */
	private static final long VALIDADE_QR_SEGUNDOS = 20;

	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;
	private final RepositorioDeNumeros repositorio;
	private final Perfil perfil;
	private final Monotonico relogio;
	private final Clock calendario;
	/**
	 * Um monitor por instância só para o connection.update: memória e banco mudam juntos por evento, como no Python, em
	 * que atualizar_status não tem await (achado do revisor da spec 07). Não é o lock do connect.
	 */
	private final Map<String, Object> monitoresDoStatus = new ConcurrentHashMap<>();

	MaquinaDeConexao(ClienteEvolution evolution, EstadoDasConexoes estado, RepositorioDeNumeros repositorio, Perfil perfil,
			Monotonico relogio, Clock calendario) {
		this.evolution = evolution;
		this.estado = estado;
		this.repositorio = repositorio;
		this.perfil = perfil;
		this.relogio = relogio;
		this.calendario = calendario;
	}

	// --- perfil ---

	/** A Evolution é compartilhada: número com instância do outro perfil nunca é operado daqui, e isso vira log de erro. */
	public boolean doPerfil(String instancia, String acao) {
		if (perfil.daInstancia(instancia)) {
			return true;
		}
		log.error("Instância {} é do outro perfil (o atendimento só opera {}*): {} ignorado", instancia,
				Perfil.PREFIXO_INSTANCIA_ATENDIMENTO, acao);
		return false;
	}

	public void exigirDoPerfil(String instancia, String acao) {
		if (!doPerfil(instancia, acao)) {
			throw new InstanciaDeOutroPerfil(instancia);
		}
	}

	// --- o connect ---

	/**
	 * Único lugar de onde sai o GET /instance/connect. Devolve "open" se já conectou; senão o estado ("connecting" ou
	 * "close", instância fechada em que o connect não saiu) e o QR conhecido. Só chama a Evolution se o estado dela é
	 * close, se passaram 60 s do último connect (ou da criação) e se não chegou connection.update ou qrcode.updated nos
	 * últimos 30 s. Lock por instância: chamadas simultâneas dão no máximo um connect. {@code pareamento} (35b):
	 * "iniciar" reinicia o prazo e "manter" o conserva; os dois limpam a marca de sessão perdida e a espera da
	 * reconexão, dentro do lock (um connect automático em voo não remarca depois). {@code estadoDaEvolution}: o state
	 * que o chamador acabou de consultar. ErroEvolution se a Evolution falhar.
	 */
	public ResultadoDaConexao iniciarConexao(Numero numero, String motivo, String estadoDaEvolution, String pareamento) {
		String instancia = numero.instancia();
		exigirDoPerfil(instancia, "iniciar a conexão");
		var lock = estado.lockDe(instancia);
		lock.lock();
		try {
			if (!"automática".equals(motivo)) {
				estado.marcarOrigem(instancia, "painel"); // 35b: o painel assumiu; QR que chegar é pareamento
			}
			if (pareamento != null && !pareamento.isEmpty()) {
				if ("iniciar".equals(pareamento)) {
					estado.marcarPareamento(numero.id());
				}
				else {
					estado.manterPareamento(numero.id());
				}
				estado.limparMarcaEReconexao(instancia, numero.id());
			}
			String atual = estadoDaEvolution != null ? estadoDaEvolution : evolution.estado(instancia);
			if ("open".equals(atual)) {
				return new ResultadoDaConexao("open", null);
			}
			if (!"close".equals(atual)) {
				return new ResultadoDaConexao("connecting", estado.qrAtual(instancia).orElse(null));
			}
			long agora = relogio.nanos();
			var ultimo = estado.ultimoConnect(instancia);
			var ativo = estado.ultimoAtivo(instancia);
			if ((ultimo.isPresent() && agora - ultimo.getAsLong() < INTERVALO_MINIMO_CONNECT)
					|| (ativo.isPresent() && agora - ativo.getAsLong() < JANELA_POS_PAREAMENTO)) {
				return new ResultadoDaConexao("close", estado.qrAtual(instancia).orElse(null));
			}
			boolean automatico = "automática".equals(motivo);
			// Marcado antes da chamada: connect que falhou também conta, para não repetir em rajada
			estado.marcarConnect(instancia, automatico ? "automática" : "painel");
			log.info("Instância {}: connect ({})", instancia, motivo);
			var resposta = evolution.qr(instancia);
			if ("open".equals(resposta.estado())) {
				return new ResultadoDaConexao("open", null);
			}
			String dataUrl = resposta.qr();
			if (automatico) {
				// 35c D3: diagnóstico sem o QR. D1: QR pedido por um connect automático é sessão perdida, mesmo que o
				// qrcode.updated nunca chegue
				log.info("Instância {}: connect automático respondeu {}", instancia, dataUrl != null ? "com QR" : "sem QR");
				if (dataUrl != null) {
					marcarSessaoPerdida(numero, null);
					return new ResultadoDaConexao("connecting", null);
				}
			}
			if (dataUrl != null) {
				estado.guardarQr(instancia, dataUrl);
			}
			return new ResultadoDaConexao("connecting", dataUrl != null ? dataUrl : estado.qrAtual(instancia).orElse(null));
		}
		finally {
			lock.unlock();
		}
	}

	void marcarSessaoPerdida(Numero numero, String aviso) {
		estado.marcarSessaoPerdida(numero.id(), numero.instancia(), aviso);
	}

	// --- webhook ---

	/** qrcode.updated: guarda o QR só em memória (nunca no banco nem no log). Payload sem QR utilizável é ignorado. */
	public void guardarQr(Numero numero, JsonNode dados) {
		if (!doPerfil(numero.instancia(), "guardar o QR")) {
			return;
		}
		String dataUrl = ClienteEvolution.qrDoEvento(dados);
		if (dataUrl == null) {
			log.warn("qrcode.updated da instância {} sem QR utilizável: ignorado", numero.instancia());
			return;
		}
		estado.qrDoEvento(numero.id(), numero.instancia(), dataUrl);
	}

	/**
	 * connection.update: state open/connecting/close vira o status do número; outro, desconhecido. O telefone vem no
	 * wuid, quando vier; se vier como "<id>@lid", é o bot_lid. Em memória: o último statusReason, o horário do último
	 * open/connecting e a contagem de 440.
	 */
	public void atualizarStatus(Numero numero, JsonNode dados) {
		if (!doPerfil(numero.instancia(), "atualizar o status")) {
			return;
		}
		String instancia = numero.instancia();
		JsonNode corpo = dados != null && dados.isObject() ? dados : null;
		String estadoDaEvolution = texto(corpo, "state");
		String status = estadoDaEvolution == null ? "desconhecido"
				: STATUS_DA_EVOLUTION.getOrDefault(estadoDaEvolution, "desconhecido");
		String motivo = motivoDaQueda(corpo);
		String wuid = texto(corpo, "wuid");
		synchronized (monitoresDoStatus.computeIfAbsent(instancia, chave -> new Object())) {
			estado.aplicarConnectionUpdate(numero.id(), instancia, estadoDaEvolution, motivo);
			repositorio.atualizarStatus(numero.id(), status, Jids.telefoneDoJid(wuid), Jids.lidDoJid(wuid));
		}
		log.info("Instância {}: {}", instancia, status);
	}

	private static String texto(JsonNode objeto, String campo) {
		JsonNode no = objeto == null ? null : objeto.get(campo);
		return no != null && no.isString() ? no.asString() : null;
	}

	/**
	 * statusReason do connection.update: código numérico (401, 408, 440...) ou texto (loggedOut). Em texto: o número
	 * sem zeros à esquerda ("440") ou o texto em minúsculas ("loggedout"). Bool, vazio e outros tipos não contam. Um
	 * "dígito" que o int() do Python não lê (como "²") vira texto, sem exceção.
	 */
	static String motivoDaQueda(JsonNode dados) {
		JsonNode bruto = dados == null ? null : dados.get("statusReason");
		if (bruto == null || bruto.isBoolean()) {
			return null;
		}
		if (bruto.isIntegralNumber()) {
			return bruto.bigIntegerValue().toString();
		}
		if (!bruto.isString() || bruto.asString().isBlank()) {
			return null;
		}
		String texto = bruto.asString().strip();
		boolean soDecimais = texto.codePoints().allMatch(Character::isDigit);
		if (soDecimais) {
			var digitos = new StringBuilder();
			texto.codePoints().forEach(c -> digitos.append(Character.digit(c, 10)));
			return new BigInteger(digitos.toString()).toString();
		}
		return texto.toLowerCase(Locale.ROOT);
	}

	// --- /qr e /reconectar do painel ---

	/**
	 * Estado do pareamento: conectado (sem QR), conectando (com o QR atual, ou null enquanto a Evolution não gera) ou
	 * desconectado depois de 5 min sem conectar. O connect só sai por {@link #iniciarConexao}.
	 */
	public Map<String, Object> qrDoNumero(Numero numero) {
		exigirDoPerfil(numero.instancia(), "pedir o QR");
		String estadoDaEvolution = evolution.estado(numero.instancia());
		if ("conectado".equals(STATUS_DA_EVOLUTION.get(estadoDaEvolution))) {
			marcarConectado(numero);
			return resposta("conectado", null);
		}
		long inicio = estado.pareamentoOuAgora(numero.id());
		if (relogio.nanos() - inicio > EstadoDasConexoes.PRAZO_PAREAMENTO) {
			return resposta("desconectado", null);
		}
		var r = iniciarConexao(numero, "qr", estadoDaEvolution, "manter");
		return depoisDoConnect(numero, r);
	}

	/** Pede um QR novo e reinicia o prazo do pareamento. */
	public Map<String, Object> reconectar(Numero numero) {
		exigirDoPerfil(numero.instancia(), "reconectar");
		// 35b: o pareamento é registrado dentro do lock, antes do connect: o qrcode.updated pode chegar antes de o
		// connect responder e não pode passar por QR sem pareamento
		var r = iniciarConexao(numero, "manual", null, "iniciar");
		return depoisDoConnect(numero, r);
	}

	private Map<String, Object> depoisDoConnect(Numero numero, ResultadoDaConexao r) {
		if ("open".equals(r.estado())) {
			marcarConectado(numero);
			return resposta("conectado", null);
		}
		repositorio.atualizarStatus(numero.id(), "conectando", null, null);
		return resposta("conectando", qrSaida(r.qr()));
	}

	private static Map<String, Object> resposta(String status, Object qr) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("status", status);
		corpo.put("qr", qr);
		return corpo;
	}

	void marcarConectado(Numero numero) {
		repositorio.atualizarStatus(numero.id(), "conectado", null, null);
		estado.removerPareamento(numero.id());
	}

	/** {"base64", "expira_em"} (20 s depois, sem fuso, em segundos) ou null sem QR. */
	public Map<String, Object> qrSaida(String dataUrl) {
		if (dataUrl == null || dataUrl.isEmpty()) {
			return null;
		}
		var qr = new LinkedHashMap<String, Object>();
		qr.put("base64", dataUrl);
		qr.put("expira_em", LocalDateTime.now(calendario).plusSeconds(VALIDADE_QR_SEGUNDOS).format(SEGUNDOS));
		return qr;
	}

	/** motivo, proxima_tentativa e aviso de /api/numeros (numeros.situacao). */
	public EstadoDasConexoes.Situacao situacao(Numero numero) {
		return estado.situacao(numero.id(), numero.instancia(), numero.status());
	}
}
