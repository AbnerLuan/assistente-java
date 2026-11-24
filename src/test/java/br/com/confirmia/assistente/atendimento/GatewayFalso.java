package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import tools.jackson.databind.json.JsonMapper;

/**
 * O gateway falso do contrato v2 (spec 13a, D7 e D17): HTTPS no loopback com o certificado sintético, {@code /auth} e
 * {@code /integracao} sob a base {@link #BASE}. O token de login é {@code brSINTETICOtok<n>}; o recibo padrão é {@code ENVIADA_IA}
 * com {@code mensagemId = emp-<8 primeiros do idPedido>}. Decifra o envelope com a chave sintética (cifra escrita à parte,
 * {@link CifraDeTeste}).
 */
public final class GatewayFalso {

	public static final String BASE = "/api/v1/external/integracao-api";
	public static final byte[] CHAVE = bytes32();
	public static final String CHAVE_B64 = java.util.Base64.getEncoder().encodeToString(CHAVE);
	public static final String CLIENT_ID = "cidSINTETICOq7w8e9r0t1y2";
	public static final String CLIENT_SECRET = "csecSINTETICOz9x8c7v6b5n4m3";
	public static final String RETORNO_TOKEN = "rtSINTETICO_Kp3Lm9Qx-Vb7Nc2Zw5Hj8Gf4Ds1Ay6";
	public static final String PREFIXO_BEARER = "brSINTETICOtok";
	public static final String URL_PUBLICA = "https://atendimento.exemplo.invalid";
	public static final String TEXTO = "Resposta do gateway.";

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static GatewayFalso unico;

	/** Uma integração recebida: o pedido HTTP e o envelope decifrado. */
	public record Integracao(ServidorFalso.Requisicao requisicao, Map<String, Object> envelope) {
	}

	/** Resposta roteirizada do /integracao. */
	@FunctionalInterface
	public interface RespostaDeIntegracao {

		void responder(ServidorFalso.Troca troca, Map<String, Object> envelope) throws Exception;
	}

	public static synchronized GatewayFalso compartilhado() {
		if (unico == null) {
			unico = new GatewayFalso();
		}
		return unico;
	}

	private static byte[] bytes32() {
		byte[] b = new byte[32];
		for (int i = 0; i < 32; i++) {
			b[i] = (byte) i;
		}
		return b;
	}

	private final ServidorFalso servidor = new ServidorFalso(true, TlsDeTeste.CONFIADO);
	public final AtomicInteger logins = new AtomicInteger();
	public final AtomicInteger integracoesRecusadas = new AtomicInteger();
	public volatile int validade = 300;
	public volatile int statusAuth = 200;
	public volatile String corpoAuth;
	public volatile long atrasoAuthMs;
	public volatile String statusRecibo = "ENVIADA_IA";
	private final ConcurrentLinkedQueue<RespostaDeIntegracao> respostas = new ConcurrentLinkedQueue<>();
	private final List<Integracao> integracoes = new CopyOnWriteArrayList<>();
	private volatile byte[] chaveEmUso = CHAVE;
	/** Roda depois de responder o /auth (a resposta leva Connection: close): o teste de ConnectError do /integracao para a escuta aqui. */
	public volatile Runnable aposAuth;
	/** Se não nulo, o /integracao só aceita este Bearer (outro recebe 401, antes de decifrar). */
	public volatile String bearerAceito;
	/** Se > 0, o 401 só sai quando essa quantidade de pedidos recusados já chegou (prende o primeiro 401 até os demais estarem em voo). */
	public volatile int recusasAntesDoPrimeiro401;

	private GatewayFalso() {
		servidor.acao(this::tratar);
	}

	public String url() {
		return servidor.url() + BASE;
	}

	public int porta() {
		return servidor.porta();
	}

	public void zerar() {
		servidor.zerar();
		servidor.acao(this::tratar);
		logins.set(0);
		integracoesRecusadas.set(0);
		validade = 300;
		statusAuth = 200;
		corpoAuth = null;
		atrasoAuthMs = 0;
		statusRecibo = "ENVIADA_IA";
		respostas.clear();
		integracoes.clear();
		chaveEmUso = CHAVE;
		aposAuth = null;
		bearerAceito = null;
		recusasAntesDoPrimeiro401 = 0;
	}

	public void parar() {
		servidor.parar();
	}

	public void religar() {
		servidor.religar();
	}

	public List<ServidorFalso.Requisicao> requisicoes() {
		return servidor.pedidos();
	}

	public List<Integracao> integracoes() {
		return new ArrayList<>(integracoes);
	}

	public List<Map<String, Object>> envelopes() {
		return integracoes.stream().map(Integracao::envelope).toList();
	}

	/** Conexões HTTP com pedido em curso AGORA (durante a espera do retorno, zero). */
	public int emCurso() {
		return servidor.emCurso();
	}

	public int maximoSimultaneo() {
		return servidor.maximoSimultaneo();
	}

	/** A próxima integração responde assim (fila; acabando, volta o recibo padrão). */
	public void proxima(RespostaDeIntegracao r) {
		respostas.add(r);
	}

	public void proximoStatus(int... status) {
		for (int s : status) {
			respostas.add((t, e) -> t.responder(s));
		}
	}

	public static String mensagemId(String idPedido) {
		return "emp-" + idPedido.substring(0, Math.min(8, idPedido.length()));
	}

	public String recibo(Map<String, Object> envelope, String status, Map<String, Object> extra) {
		var dados = new LinkedHashMap<String, Object>();
		dados.put("idPedido", envelope.get("idPedido"));
		dados.put("mensagemId", mensagemId(String.valueOf(envelope.get("idPedido"))));
		dados.put("status", status == null ? statusRecibo : status);
		dados.putAll(extra);
		return JSON.writeValueAsString(Map.of("payload", CifraDeTeste.cifrar(dados, chaveEmUso)));
	}

	public String recibo(Map<String, Object> envelope) {
		return recibo(envelope, null, Map.of());
	}

	/** O corpo de um retorno (o que o gateway manda ao callback): {@code {"payload": ...}}; chaves APAGAR somem. */
	public static String corpoDoRetorno(String idPedido, Map<String, Object> campos) {
		return JSON.writeValueAsString(Map.of("payload", CifraDeTeste.cifrar(dadosDoRetorno(idPedido, campos), CHAVE)));
	}

	public static final Object APAGAR = new Object();

	public static Map<String, Object> dadosDoRetorno(String idPedido, Map<String, Object> campos) {
		var d = new LinkedHashMap<String, Object>();
		d.put("versao", 2);
		d.put("idPedido", idPedido);
		d.put("mensagemId", mensagemId(String.valueOf(idPedido)));
		d.put("status", "CONCLUIDO");
		d.put("acao", "responder");
		d.put("mensagens", List.of(TEXTO));
		d.putAll(campos);
		d.values().removeIf(v -> v == APAGAR);
		return d;
	}

	public static String corpoDoRetorno(String idPedido) {
		return corpoDoRetorno(idPedido, Map.of());
	}

	@SuppressWarnings("unchecked")
	private void tratar(ServidorFalso.Troca t) throws Exception {
		String caminho = t.pedido.caminho();
		if (caminho.endsWith("/auth")) {
			int n = logins.incrementAndGet();
			if (atrasoAuthMs > 0) {
				Thread.sleep(atrasoAuthMs);
			}
			if (statusAuth != 200) {
				t.responder(statusAuth);
				return;
			}
			String corpo = corpoAuth != null ? corpoAuth
					: JSON.writeValueAsString(Map.of("token", PREFIXO_BEARER + n, "segundosParaExpiracao", validade));
			if (aposAuth != null) {
				t.fecharDepois();
			}
			t.responder(200, corpo);
			if (aposAuth != null) {
				aposAuth.run();
			}
			return;
		}
		if (!caminho.endsWith("/integracao")) {
			t.responder(404);
			return;
		}
		if (bearerAceito != null && !("Bearer " + bearerAceito).equals(t.pedido.header("authorization"))) {
			integracoesRecusadas.incrementAndGet();
			long limite = System.nanoTime() + 20_000_000_000L;
			while (integracoesRecusadas.get() < recusasAntesDoPrimeiro401 && System.nanoTime() < limite) {
				Thread.sleep(5);
			}
			t.responder(401);
			return;
		}
		var envelope = CifraDeTeste.decifrar(String.valueOf(JSON.readTree(t.pedido.corpo()).path("payload").asString()), chaveEmUso);
		integracoes.add(new Integracao(t.pedido, envelope));
		var r = respostas.poll();
		if (r != null) {
			r.responder(t, envelope);
			return;
		}
		t.responder(200, recibo(envelope));
	}
}
