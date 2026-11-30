package br.com.confirmia.assistente.numeros.conexao;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.ia.ConexaoDosNumeros;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * O estado em memória da conexão dos números (D3 da spec 07): os dicionários de módulo do numeros.py:276-286, :411-413
 * e :633. Começa vazio a cada subida e nunca vai para o banco; o QR nunca vai para o log. O Python é de uma thread só,
 * então cada trecho sem await é atômico lá: aqui, cada operação composta é um método {@code synchronized} curto, que
 * nunca segura chamada HTTP nem conexão do banco. O que segura a chamada à Evolution é o lock por instância
 * ({@link #lockDe}).
 */
@Component
public class EstadoDasConexoes implements ConexaoDosNumeros {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	private static final long SEGUNDO = 1_000_000_000L;
	/** s de validade do QR em memória (VALIDADE_QR_EM_MEMORIA). */
	static final long VALIDADE_QR = 60 * SEGUNDO;
	/** Prazo do pareamento: sem ler o QR nesse tempo, /qr para de pedir códigos novos. */
	static final long PRAZO_PAREAMENTO = 5 * 60 * SEGUNDO;
	static final int LIMITE_CONFLITOS = 10;
	static final long JANELA_CONFLITOS = 5 * 60 * SEGUNDO;
	static final long INTERVALO_LOG_CONFLITO = 30 * 60 * SEGUNDO;

	/** A espera da reconexão automática de um número (numeros._reconexao). */
	record Reconexao(int n, long devido, int respondidas, String proxima) {
	}

	/** motivo, proxima_tentativa e aviso de /api/numeros. */
	public record Situacao(String motivo, String proximaTentativa, String aviso, String conexao) {
	}

	private record QrGuardado(String dataUrl, long em) {
	}

	/** Monitor de quem cria: a checagem do banco e de "em criação" e a marca/INSERT são uma seção só. */
	private final Object criacao = new Object();

	private final Monotonico relogio;

	private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();
	private final Map<String, Long> ultimoConnect = new HashMap<>();
	private final Map<String, Long> ultimoAtivo = new HashMap<>();
	private final Map<String, QrGuardado> qrAtual = new HashMap<>();
	private final Map<String, String> motivoDaQueda = new HashMap<>();
	private final Map<Long, Reconexao> reconexao = new HashMap<>();
	private final Map<String, List<Long>> conflitos = new HashMap<>();
	private final Map<String, Long> conflitoLogadoEm = new HashMap<>();
	private final Map<String, String> avisos = new LinkedHashMap<>();
	private final Map<String, String> origemDoConnect = new HashMap<>();
	private final Set<String> sessaoPerdidaLogada = new HashSet<>();
	private final Map<Long, Long> pareamentos = new HashMap<>();
	private final Set<String> criando = new HashSet<>();
	private final Map<Long, Integer> ciclosSemResposta = new HashMap<>();

	EstadoDasConexoes(Monotonico relogio) {
		this.relogio = relogio;
	}

	/**
	 * Roda a seção de criação sob o monitor único de quem cria (cadastro e conectar-novo): a checagem do banco e de "em criação" e a
	 * marca ou o INSERT não podem se intercalar com a de outro pedido.
	 */
	public void naCriacao(Runnable secao) {
		synchronized (criacao) {
			secao.run();
		}
	}

	/** Como {@link #naCriacao(Runnable)}, devolvendo o resultado da seção. */
	public <T> T naCriacaoCom(Supplier<T> secao) {
		synchronized (criacao) {
			return secao.get();
		}
	}

	/** Lock justo por instância (D4), segurado durante a chamada à Evolution, como o asyncio.Lock do Python. */
	public ReentrantLock lockDe(String instancia) {
		return locks.computeIfAbsent(instancia, i -> new ReentrantLock(true));
	}

	// --- zerar ---

	/** reiniciar_estado (:289-294): não zera pareamentos, "em criação" nem ciclos sem resposta. */
	public synchronized void reiniciar() {
		ultimoConnect.clear();
		ultimoAtivo.clear();
		qrAtual.clear();
		motivoDaQueda.clear();
		reconexao.clear();
		conflitos.clear();
		conflitoLogadoEm.clear();
		avisos.clear();
		origemDoConnect.clear();
		sessaoPerdidaLogada.clear();
	}

	/** Apoio de teste: o reiniciar mais pareamentos, "em criação" e ciclos (a fixture do Python). */
	public synchronized void reiniciarTudo() {
		reiniciar();
		pareamentos.clear();
		criando.clear();
		ciclosSemResposta.clear();
	}

	/** _esquecer (:297-303): a instância e a reconexão do número; o pareamento fica (quem tira é a exclusão). */
	public synchronized void esquecer(br.com.confirmia.assistente.numeros.banco.Numero numero) {
		String i = numero.instancia();
		ultimoConnect.remove(i);
		ultimoAtivo.remove(i);
		qrAtual.remove(i);
		motivoDaQueda.remove(i);
		conflitos.remove(i);
		conflitoLogadoEm.remove(i);
		avisos.remove(i);
		origemDoConnect.remove(i);
		sessaoPerdidaLogada.remove(i);
		reconexao.remove(numero.id());
	}

	// --- consultas ---

	public synchronized OptionalLong ultimoConnect(String instancia) {
		return opcional(ultimoConnect.get(instancia));
	}

	public synchronized OptionalLong ultimoAtivo(String instancia) {
		return opcional(ultimoAtivo.get(instancia));
	}

	private static OptionalLong opcional(Long valor) {
		return valor == null ? OptionalLong.empty() : OptionalLong.of(valor);
	}

	public synchronized Optional<String> origemDoConnect(String instancia) {
		return Optional.ofNullable(origemDoConnect.get(instancia));
	}

	/** O statusReason do último close, em texto ("440", "loggedout"), ou null. */
	public synchronized String motivoDaQueda(String instancia) {
		return motivoDaQueda.get(instancia);
	}

	/** O último close foi logout (401 ou loggedOut): só volta lendo o QR de novo. */
	public synchronized boolean sessaoEncerrada(String instancia) {
		return logout(motivoDaQueda.get(instancia));
	}

	static boolean logout(String motivo) {
		return "401".equals(motivo) || "loggedout".equals(motivo);
	}

	public synchronized boolean sessaoPerdidaLogada(String instancia) {
		return sessaoPerdidaLogada.contains(instancia);
	}

	public synchronized Optional<String> aviso(String instancia) {
		return Optional.ofNullable(avisos.get(instancia));
	}

	public synchronized OptionalLong pareamentoDe(long numeroId) {
		return opcional(pareamentos.get(numeroId));
	}

	public synchronized boolean emCriacao(String instancia) {
		return criando.contains(instancia);
	}

	public synchronized int ciclosSemResposta(long numeroId) {
		return ciclosSemResposta.getOrDefault(numeroId, 0);
	}

	/** O QR vigente (até 60 s depois de chegar); vencido, é apagado. */
	public synchronized Optional<String> qrAtual(String instancia) {
		QrGuardado g = qrAtual.get(instancia);
		if (g == null) {
			return Optional.empty();
		}
		if (relogio.nanos() - g.em() > VALIDADE_QR) {
			qrAtual.remove(instancia);
			return Optional.empty();
		}
		return Optional.of(g.dataUrl());
	}

	/** LIMITE_CONFLITOS ou mais connection.update com statusReason 440 na janela móvel. */
	public synchronized boolean conflitoAtivo(String instancia) {
		List<Long> marcas = conflitos.get(instancia);
		if (marcas == null || marcas.isEmpty()) {
			return false;
		}
		long agora = relogio.nanos();
		marcas.removeIf(m -> agora - m > JANELA_CONFLITOS);
		return marcas.size() >= LIMITE_CONFLITOS;
	}

	/**
	 * A conexão que a pessoa vê (spec U5 lote 2, U5): {@code conectado} só com o status conectado; {@code conectando} só enquanto há
	 * pareamento ativo (QR em leitura, dentro do prazo); o resto é {@code desconectado}. Depois de um logout a Evolution manda
	 * "connecting" e o status gravado fica "conectando", mas sem pareamento isso é desconectado. O status gravado não muda.
	 */
	@Override
	public synchronized String conexao(long numeroId, String status) {
		if ("conectado".equals(status)) {
			return "conectado";
		}
		Long inicio = pareamentos.get(numeroId);
		return inicio != null && relogio.nanos() - inicio <= PRAZO_PAREAMENTO ? "conectando" : "desconectado";
	}

	/** A situação de um número para /api/numeros (numeros.situacao): nada de segredo nem de QR. */
	public synchronized Situacao situacao(long numeroId, String instancia, String status) {
		String motivo = null;
		String proxima = null;
		if (!"conectado".equals(status)) {
			Reconexao r = reconexao.get(numeroId);
			if (conflitoAtivo(instancia)) {
				motivo = "conflito";
			}
			else if (sessaoEncerrada(instancia)) {
				motivo = "sessao_encerrada";
			}
			else if (r != null) {
				motivo = "reconectando";
				proxima = r.proxima();
			}
		}
		return new Situacao(motivo, proxima, avisos.get(instancia), conexao(numeroId, status));
	}

	// --- escritas simples ---

	public synchronized void marcarPareamento(long numeroId) {
		pareamentos.put(numeroId, relogio.nanos());
	}

	synchronized void manterPareamento(long numeroId) {
		pareamentos.putIfAbsent(numeroId, relogio.nanos());
	}

	/** O início do pareamento, criando-o agora se ainda não havia (o setdefault do qr_do_numero). */
	synchronized long pareamentoOuAgora(long numeroId) {
		return pareamentos.computeIfAbsent(numeroId, i -> relogio.nanos());
	}

	public synchronized void removerPareamento(long numeroId) {
		pareamentos.remove(numeroId);
	}

	public synchronized void marcarCriando(String instancia) {
		criando.add(instancia);
	}

	public synchronized void desmarcarCriando(String instancia) {
		criando.remove(instancia);
	}

	synchronized void marcarConnect(String instancia) {
		ultimoConnect.put(instancia, relogio.nanos());
	}

	synchronized void marcarConnect(String instancia, String origem) {
		ultimoConnect.put(instancia, relogio.nanos());
		origemDoConnect.put(instancia, origem);
	}

	synchronized void marcarOrigem(String instancia, String origem) {
		origemDoConnect.put(instancia, origem);
	}

	synchronized void guardarQr(String instancia, String dataUrl) {
		qrAtual.put(instancia, new QrGuardado(dataUrl, relogio.nanos()));
	}

	/** O painel assumiu (ação do pareamento): limpa a marca de sessão perdida e a espera da reconexão. */
	synchronized void limparMarcaEReconexao(String instancia, long numeroId) {
		motivoDaQueda.remove(instancia);
		reconexao.remove(numeroId);
	}

	synchronized void limparReconexao(long numeroId) {
		reconexao.remove(numeroId);
	}

	synchronized Reconexao reconexaoDe(long numeroId) {
		return reconexao.get(numeroId);
	}

	synchronized void guardarReconexao(long numeroId, Reconexao r) {
		reconexao.put(numeroId, r);
	}

	/** O desconectar pelo painel (numeros.py:599-607): logout pedido por quem opera, nunca reconectar sozinho. */
	public synchronized void aposDesconectar(long numeroId, String instancia) {
		pareamentos.remove(numeroId);
		reconexao.remove(numeroId);
		motivoDaQueda.put(instancia, "401");
		qrAtual.remove(instancia);
	}

	synchronized void zerarCiclosFora(Set<Long> ativos) {
		ciclosSemResposta.keySet().removeIf(id -> !ativos.contains(id));
	}

	synchronized int contarCicloSemResposta(long numeroId) {
		return ciclosSemResposta.merge(numeroId, 1, Integer::sum);
	}

	synchronized void zerarCicloSemResposta(long numeroId) {
		ciclosSemResposta.remove(numeroId);
	}

	/** Troca os avisos de duplicado e devolve (instância, aviso) dos que são novos ou mudaram (para o log). */
	synchronized Map<String, String> trocarAvisos(Map<String, String> novos) {
		var mudaram = new LinkedHashMap<String, String>();
		novos.forEach((instancia, aviso) -> {
			if (!aviso.equals(avisos.get(instancia))) {
				mudaram.put(instancia, aviso);
			}
		});
		avisos.clear();
		avisos.putAll(novos);
		return mudaram;
	}

	synchronized void limparAvisos() {
		avisos.clear();
	}

	// --- operações compostas (cada uma é um trecho sem await do Python) ---

	/**
	 * A parte em memória do connection.update (numeros.atualizar_status): o último ativo (menos no close de logout), o
	 * open que apaga QR, motivo e reconexão, o close que grava o motivo (menos sobre uma sessão já encerrada) e o 440.
	 */
	synchronized void aplicarConnectionUpdate(long numeroId, String instancia, String estado, String motivo) {
		boolean logout = "close".equals(estado) && logout(motivo);
		if (!logout) {
			// Qualquer connection.update (inclusive close de queda ou pós-leitura do QR) é atividade: a Evolution está
			// reconectando sozinha e um connect agora abriria uma conexão paralela
			ultimoAtivo.put(instancia, relogio.nanos());
		}
		if ("open".equals(estado)) {
			qrAtual.remove(instancia);
			motivoDaQueda.remove(instancia);
			reconexao.remove(numeroId);
		}
		else if ("close".equals(estado) && !(sessaoEncerrada(instancia) && !logout(motivo))) {
			// 35b: close de queda não apaga a marca de sessão encerrada; só open, /qr, Reconectar, Conectar novo e
			// exclusão a limpam
			motivoDaQueda.put(instancia, motivo);
		}
		if ("440".equals(motivo)) {
			registrarConflito(instancia);
		}
	}

	private void registrarConflito(String instancia) {
		long agora = relogio.nanos();
		List<Long> marcas = conflitos.computeIfAbsent(instancia, i -> new ArrayList<>());
		marcas.add(agora);
		marcas.removeIf(m -> agora - m > JANELA_CONFLITOS);
		if (marcas.size() < LIMITE_CONFLITOS) {
			return;
		}
		Long ultimo = conflitoLogadoEm.get(instancia);
		if (ultimo == null || agora - ultimo >= INTERVALO_LOG_CONFLITO) {
			conflitoLogadoEm.put(instancia, agora);
			log.error("Conflito de sessão na instância {}: {} conexões substituídas em {} min", instancia, marcas.size(),
					JANELA_CONFLITOS / SEGUNDO / 60);
		}
	}

	/** O qrcode.updated com QR utilizável: sem pareamento, é sessão perdida; com, é guardado e conta como atividade. */
	synchronized void qrDoEvento(long numeroId, String instancia, String dataUrl) {
		if (qrSemPareamento(numeroId, instancia)) {
			marcarSessaoPerdida(numeroId, instancia, null);
			return;
		}
		guardarQr(instancia, dataUrl);
		ultimoAtivo.put(instancia, relogio.nanos()); // QR chegando também é atividade (D1)
	}

	/**
	 * 35b D1: QR que ninguém pediu pelo painel (sem pareamento em andamento, ou vindo de um connect da reconexão
	 * automática) só aparece quando a sessão não existe mais na Evolution.
	 */
	private boolean qrSemPareamento(long numeroId, String instancia) {
		if ("automática".equals(origemDoConnect.get(instancia))) {
			return true;
		}
		Long inicio = pareamentos.get(numeroId);
		return inicio == null || relogio.nanos() - inicio > PRAZO_PAREAMENTO;
	}

	/** Mesmo efeito do 401 (35b D1). {@code aviso} troca o texto do WARNING (35c D2); sai uma vez por instância. */
	synchronized void marcarSessaoPerdida(long numeroId, String instancia, String aviso) {
		if (!sessaoEncerrada(instancia)) {
			motivoDaQueda.put(instancia, "401");
		}
		reconexao.remove(numeroId);
		pareamentos.remove(numeroId);
		qrAtual.remove(instancia);
		if (sessaoPerdidaLogada.add(instancia)) {
			if (aviso != null) {
				log.warn("Instância {}: {}: leia o QR de novo", instancia, aviso);
			}
			else {
				log.warn("Instância {}: a sessão não existe mais na Evolution (pediu QR sem pareamento): leia o QR de novo",
						instancia);
			}
		}
	}
}
