package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/**
 * As esperas pelo retorno do gateway em memória (D9, gateway.py:490-677): o mapa {@code idPedido -> Espera} sob um monitor único (o
 * {@code _trava_esperas}) e um {@link CompletableFuture} por espera. {@code resolver} e {@code aplicarRecibo} decidem sob o monitor e
 * completam o futuro FORA dele. Um reinício perde as esperas (a recuperação da 12b refaz o pedido com outro idPedido). Nada aqui faz
 * rede nem WhatsApp. Não é final: os testes a espionam.
 */
@Component("esperasDoRetorno")
@NoPerfilAtendimento
public class EsperasDoGateway {

	private static final Logger log = LoggerFactory.getLogger(EsperasDoGateway.class);
	/** Os identificadores públicos que um retorno pode trazer: cada um, se vier, precisa ser o do envio. */
	static final List<String> IDENTIFICADORES = List.of("conversaId", "numeroRemetente", "numeroColaborador", "numeroComandos", "jid");
	static final int MAX_DESCARTES = 20;
	/** Retornos guardados antes do recibo, por pedido (mensagemId diferentes); além disso, descartados. */
	static final int MAX_ANTECIPADOS = 5;
	private static final Pattern ID_LEGIVEL = Pattern.compile("[0-9A-Za-z-]{1,64}");

	/** O pedido em espera. Nada daqui escolhe o destino do envio: quem envia é a tarefa do pedido. */
	public static final class Espera {

		private final CompletableFuture<Map<String, Object>> futuro = new CompletableFuture<>();
		private final Object conversaId;
		private final Map<String, String> identificadores;
		private volatile String mensagemId;
		/** O retorno aceito (vale uma vez); null enquanto não chegou. */
		private Map<String, Object> retorno;
		/** Antes do recibo: um retorno por mensagemId (a chave null é "sem o campo"); o recibo escolhe o que bate. */
		private final Map<String, Map<String, Object>> antecipados = new LinkedHashMap<>();

		private Espera(Object conversaId, Map<String, String> identificadores) {
			this.conversaId = conversaId;
			this.identificadores = new HashMap<>(identificadores);
		}

		public CompletableFuture<Map<String, Object>> futuro() {
			return futuro;
		}

		public String mensagemId() {
			return mensagemId;
		}

		public Object conversaId() {
			return conversaId;
		}
	}

	private final Clock relogio;
	private final Map<String, Espera> esperando = new HashMap<>();
	/** O monitor único: a decisão de aceitar um retorno é atômica sob ele. */
	private final Object trava = new Object();
	private final ArrayDeque<Map<String, Object>> descartes = new ArrayDeque<>();

	public EsperasDoGateway(Clock relogio) {
		this.relogio = relogio;
	}

	/** O idPedido só se tem a forma de um id: nada que venha de fora com outro formato vai ao log. */
	public static String idLegivel(Object valor) {
		return valor instanceof String texto && ID_LEGIVEL.matcher(texto).matches() ? texto : null;
	}

	public void descartar(String codigo, Object idPedido) {
		String legivel = idLegivel(idPedido);
		var item = new LinkedHashMap<String, Object>();
		item.put("em", Tempo.agora(relogio));
		item.put("codigo", codigo);
		item.put("id_pedido", legivel);
		synchronized (descartes) {
			descartes.addFirst(item);
			while (descartes.size() > MAX_DESCARTES) {
				descartes.removeLast();
			}
		}
		log.warn("Gateway da empresa: retorno descartado ({}), pedido {}", codigo, legivel != null ? legivel : "-");
	}

	/** Os {@value #MAX_DESCARTES} mais novos primeiro. */
	public List<Map<String, Object>> descartes() {
		synchronized (descartes) {
			return new ArrayList<>(descartes);
		}
	}

	/** Antes do POST: o retorno pode chegar antes do recibo. */
	public Espera registrar(String idPedido, Object conversaId, Map<String, String> identificadores) {
		var espera = new Espera(conversaId, identificadores);
		synchronized (trava) {
			esperando.put(idPedido, espera);
		}
		return espera;
	}

	/** No fim do pedido: sai do registro e o futuro, se ninguém o resolveu, é cancelado (nada fica pendurado). */
	public void soltar(String idPedido, Espera espera) {
		int sobrando;
		synchronized (trava) {
			if (esperando.get(idPedido) == espera) {
				esperando.remove(idPedido);
			}
			sobrando = espera.antecipados.size();
			espera.antecipados.clear();
			if (!espera.futuro.isDone()) {
				espera.futuro.cancel(false);
			}
		}
		for (int i = 0; i < sobrando; i++) {
			descartar("repetido", idPedido);
		}
	}

	private static String comoTexto(Object valor) {
		if (valor instanceof Boolean) {
			return null;
		}
		if (valor instanceof Number n && !(valor instanceof Double) && !(valor instanceof Float)) {
			return n.toString();
		}
		return valor instanceof String s ? s : null;
	}

	/**
	 * Qualquer identificador público presente no retorno que não seja o do pedido. Eles nunca mudam o destino: só servem para recusar um
	 * retorno trocado (inclusive o identificador que o pedido não tem).
	 */
	public boolean destinoDivergente(Espera espera, Map<String, Object> dados) {
		for (String campo : IDENTIFICADORES) {
			Object valor = dados.get(campo);
			if (valor == null) {
				continue;
			}
			String esperado = espera.identificadores.get(campo);
			if (esperado == null || !esperado.equals(comoTexto(valor))) {
				return true;
			}
		}
		return false;
	}

	/** Entrega o retorno à tarefa do pedido. null = aceito; senão o código do descarte. Síncrono e curto: nenhum I/O. */
	public String resolver(String idPedido, Map<String, Object> dados) {
		Espera espera;
		synchronized (trava) {
			espera = esperando.get(idPedido);
			if (espera == null) {
				return "pedido_desconhecido";
			}
			if (espera.retorno != null || espera.futuro.isDone()) {
				return "repetido";
			}
			Object mensagemId = dados.get("mensagemId");
			// Presente e que não é texto nunca é o do recibo (antes ou depois dele); só a ausência (ou null) vale como "sem mensagemId"
			if (mensagemId != null && !(mensagemId instanceof String)) {
				return "mensagem_id_diferente";
			}
			String id = (String) mensagemId;
			String doRecibo = espera.mensagemId;
			if (doRecibo != null && id != null && !id.equals(doRecibo)) {
				return "mensagem_id_diferente";
			}
			if (destinoDivergente(espera, dados)) {
				return "destino_divergente";
			}
			if (doRecibo == null) {
				// Antes do recibo: guardado pelo mensagemId; o recibo decide qual vale
				if (espera.antecipados.containsKey(id) || espera.antecipados.size() >= MAX_ANTECIPADOS) {
					return "repetido";
				}
				espera.antecipados.put(id, dados);
				return null;
			}
			espera.retorno = dados;
		}
		espera.futuro.complete(dados);
		return null;
	}

	/**
	 * Com o recibo, o mensagemId passa a valer. Dos retornos guardados antes dele, o que bate (ou o sem mensagemId, se nenhum bate) vai
	 * para o futuro quando o pedido espera retorno; os de outro mensagemId são descartados, e os que sobram num pedido sem retorno também.
	 */
	public void aplicarRecibo(Espera espera, String idPedido, String mensagemId, boolean esperaRetorno) {
		var descartados = new ArrayList<String>();
		Map<String, Object> entregar = null;
		synchronized (trava) {
			espera.mensagemId = mensagemId;
			var antecipados = new LinkedHashMap<>(espera.antecipados);
			espera.antecipados.clear();
			boolean temEscolhida;
			String escolhida = null;
			if (!esperaRetorno) {
				temEscolhida = false;
			}
			else if (antecipados.containsKey(mensagemId)) {
				temEscolhida = true;
				escolhida = mensagemId;
			}
			else {
				temEscolhida = antecipados.containsKey(null);
			}
			for (String chave : antecipados.keySet()) {
				if (chave != null && !chave.equals(mensagemId)) {
					descartados.add("mensagem_id_diferente");
				}
				else if (!temEscolhida || !java.util.Objects.equals(chave, escolhida)) {
					descartados.add("repetido");
				}
			}
			if (temEscolhida && !espera.futuro.isDone()) {
				espera.retorno = antecipados.get(escolhida);
				entregar = espera.retorno;
			}
		}
		for (String codigo : descartados) {
			descartar(codigo, idPedido);
		}
		if (entregar != null) {
			espera.futuro.complete(entregar);
		}
	}

	// --- ganchos de teste ---

	/** Esquece tudo (esperas e descartes). */
	public void zerar() {
		synchronized (trava) {
			for (Espera e : esperando.values()) {
				e.futuro.cancel(false);
			}
			esperando.clear();
		}
		synchronized (descartes) {
			descartes.clear();
		}
	}

	public int registradas() {
		synchronized (trava) {
			return esperando.size();
		}
	}

	/** O mensagemId aplicado pelo recibo, ou null. */
	public String mensagemIdDe(String idPedido) {
		Espera e;
		synchronized (trava) {
			e = esperando.get(idPedido);
		}
		return e == null ? null : e.mensagemId();
	}
}
