package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa.Pedido;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import br.com.confirmia.assistente.central.LembretesDaCentral;
import br.com.confirmia.assistente.central.RevisoesDaCentral;
import br.com.confirmia.assistente.central.RotinaDaCentral;

/**
 * Base dos testes das rotinas da spec 11b (lembretes das pendencias e revisoes do mes). Estende a base da 11a e acrescenta:
 * CENTRAL_NUMERO = 5500000000001 (sem ele as rotinas nao rodam, D4), a conversa do dono criada, uma Central de rotina
 * ({@link RotinaFalsa}) montada na regra da {@link br.com.confirmia.assistente.central.CentralFalsa} e o roteiro por envio
 * da Evolution falsa ({@link #resultadosDeEnvio(String...)}).
 *
 * <p>
 * TRAVA ABSOLUTA (CA11b.1): no AfterEach, todo sendText registrado na Evolution falsa tem como destino o jid do dono sintetico,
 * na instancia do numero principal, e nada de grupo; todo pedido da Central ja esta na CentralFalsa (loopback).
 *
 * <p>
 * Interface de producao esperada: {@code central.LembretesDaCentral#verificarUmaVez(AtomicBoolean)},
 * {@code central.RevisoesDaCentral#verificarUmaVez(AtomicBoolean)}, {@code central.RotinaDaCentral#volta(AtomicBoolean)}.
 */
public abstract class BaseDaRotina extends BaseDaCentral {

	public static final String DONO_NUMERO = "5500000000001";
	public static final String GERADA = "2026-10-01T15:00:00Z";
	public static final String TEXTO_REV = "Revisão de setembro: receitas R$ 5.000,00, despesas R$ 3.200,00, saldo R$ 1.800,00.";
	public static final String LEMB = "2026-10-18T11:00:00Z";
	/** O lembrarEm de LEMB como a reserva o guarda (UTC, isoformat com segundos). */
	public static final String LEMB_RESERVA = "2026-10-18T11:00:00+00:00";

	@DynamicPropertySource
	static void numeroDaRotina(DynamicPropertyRegistry registro) {
		// registro direto (e nao sobrescrever): o @DynamicPropertySource do filho roda antes, grava a sua no mapa da BaseDaCentral, e esta
		// vence so quando o filho nao pediu outra (a da BaseDaCentral, registrada depois, devolve a do filho)
		registro.add("assistente.central.numero", () -> DONO_NUMERO);
	}

	@Autowired
	protected LembretesDaCentral lembretes;
	@Autowired
	protected RevisoesDaCentral revisoes;
	/** Ausente quando a Central nao esta configurada na subida (CA11b.13): so os testes de lembretes e revisoes a chamam. */
	@Autowired(required = false)
	protected RotinaDaCentral rotina;

	protected final RotinaFalsa falsa = new RotinaFalsa();
	private final ConcurrentLinkedQueue<String> roteiroDeEnvios = new ConcurrentLinkedQueue<>();
	protected DadosDaConversa dono;

	@BeforeEach
	void prepararRotina() {
		// os avisos de hora em hora e a ultima consulta das revisoes sao memoria do processo: um teste nao herda o do outro
		relogio.monotonico().avancar(Duration.ofSeconds(3601));
		falsa.zerar();
		central.regra(falsa::atender);
		resultadosDeEnvio();
		dono = conv(donoDaRotina());
	}

	/** O jid do dono da Central neste contexto (CENTRAL_NUMERO): so ele recebe envio das rotinas (CA11b.1, CA11b.12). */
	protected String donoDaRotina() {
		return DONO;
	}

	@AfterEach
	void conferirTravaDaRotina() {
		evo.antesDeResponderSendText(null);
		for (Enviado e : envios()) {
			if (e.text().equals("pronto")) {
				// a resposta do agente (texto final do roteiro da Anthropic falsa) sai para a conversa de quem escreveu: nao e envio da rotina
				continue;
			}
			assertThat(e.number()).as("TRAVA (CA11b.1): so o dono sintetico recebe envio da Central").isEqualTo(donoDaRotina());
			assertThat(e.number()).as("TRAVA: jid sintetico").startsWith("55000000000");
			assertThat(e.instancia()).as("so pelo numero principal").isEqualTo(principal());
		}
		for (Pedido p : central.pedidos()) {
			assertThat(p.header("authorization")).as("pedido da Central sempre com o token").isEqualTo("Bearer " + TOKEN);
		}
	}

	// --- volta ---

	protected int volta() {
		return lembretes.verificarUmaVez(new AtomicBoolean());
	}

	protected int voltaRev() {
		return revisoes.verificarUmaVez(new AtomicBoolean());
	}

	protected void voltaCompleta() {
		rotina.volta(new AtomicBoolean());
	}

	// --- itens ---

	protected static Map<String, Object> item(long id, String texto, String lembrar) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", id);
		m.put("titulo", "Pagar IPVA");
		m.put("texto", texto);
		m.put("lembrarEm", lembrar);
		m.put("status", "A_FAZER");
		m.put("prioridade", "ALTA");
		m.put("atrasada", false);
		return m;
	}

	protected static Map<String, Object> item() {
		return item(7, "Pagar IPVA (vence hoje, alta)", LEMB);
	}

	protected static Map<String, Object> rev(String competencia, String gerada, Object texto, boolean atualizada) {
		var m = new LinkedHashMap<String, Object>();
		m.put("competencia", competencia);
		m.put("atualizada", atualizada);
		m.put("texto", texto);
		m.put("dados", Map.of("saldo", 1800));
		m.put("geradaEm", gerada);
		m.put("enviadaEm", null);
		return m;
	}

	protected static Map<String, Object> rev(String competencia, Object texto) {
		return rev(competencia, GERADA, texto, false);
	}

	protected static Map<String, Object> rev() {
		return rev("2026-09", GERADA, TEXTO_REV, false);
	}

	// --- banco ---

	protected Map<String, Object> reserva(long id, String lembrarEm) {
		return jdbc.sql("SELECT * FROM central_lembrete WHERE pendencia_id = ? AND lembrar_em = ?").params(id, lembrarEm).query()
				.listOfRows().stream().findFirst().orElse(null);
	}

	protected Map<String, Object> reserva() {
		return reserva(7, LEMB_RESERVA);
	}

	protected Map<String, Object> reservaRev(String competencia, String gerada) {
		return jdbc.sql("SELECT * FROM central_revisao WHERE competencia = ? AND gerada_em = ?").params(competencia, gerada).query()
				.listOfRows().stream().findFirst().orElse(null);
	}

	protected Map<String, Object> reservaRev() {
		return reservaRev("2026-09", GERADA);
	}

	protected int reservas() {
		return contar("central_lembrete", "");
	}

	protected int reservasRev() {
		return contar("central_revisao", "");
	}

	protected void semearReserva(long id, String lembrarEm, String reservadoEm, String enviadoEm, String marcadoEm) {
		jdbc.sql("INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em, enviado_em, marcado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?)").params(id, lembrarEm, dono.id(), reservadoEm, enviadoEm, marcadoEm).update();
	}

	protected void semearReservaRev(String competencia, String gerada, String reservadoEm, String enviadoEm, String marcadoEm) {
		jdbc.sql("INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em, enviado_em, marcado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?)").params(competencia, gerada, dono.id(), reservadoEm, enviadoEm, marcadoEm).update();
	}

	protected int mensagensEnviadas() {
		return contar("mensagem_enviada", "");
	}

	/** O ISO de segundos do relogio de teste (calendario de Sao Paulo, sem deslocamento) menos/mais os segundos. */
	protected String em(long segundos) {
		return agoraMais(segundos);
	}

	// --- Evolution falsa por envio ---

	/**
	 * O resultado de cada sendText, em ordem; depois da lista, "ok". Cada item: "ok", "400", "500", "timeout" (silencio),
	 * "atraso:<ms>" (responde ok depois de esperar) ou "<modo>@<ms>" (espera e depois falha/responde no modo). Cada envio entra
	 * em {@code falsa.ordem} como {@code envio:<modo>}. Tudo no loopback.
	 */
	protected void resultadosDeEnvio(String... resultados) {
		roteiroDeEnvios.clear();
		roteiroDeEnvios.addAll(List.of(resultados));
		evo.antesDeResponderSendText((pedido, id) -> {
			String r = roteiroDeEnvios.poll();
			String modo = r == null ? "ok" : r;
			long atraso = 0;
			if (modo.startsWith("atraso:")) {
				atraso = Long.parseLong(modo.substring("atraso:".length()));
				modo = "ok";
			}
			int arroba = modo.indexOf('@');
			if (arroba > 0) {
				atraso = Long.parseLong(modo.substring(arroba + 1));
				modo = modo.substring(0, arroba);
			}
			falsa.ordem.add("envio:" + modo);
			if (modo.equals("ok")) {
				evo.curar("sendtext");
			}
			else {
				evo.falhar("sendtext", modo);
			}
			if (atraso > 0) {
				dormir(atraso);
			}
		});
	}

	protected List<String> textos() {
		return textosEnviados();
	}

	protected int tentativas() {
		return todosOsEnvios().size();
	}

	protected int marcacoesDeLembrete() {
		return central.pedidos("POST", "/lembrete-enviado").size();
	}

	protected int marcacoesDeRevisao() {
		return central.pedidos("POST", "/enviada").size();
	}

	protected int consultasDeRevisao() {
		return central.pedidos("GET", "/revisoes/pendentes").size();
	}

	protected int consultasDeLembrete() {
		return central.pedidos("GET", "/pendencias/lembretes").size();
	}

	/** O WARNING que contem o trecho (com o nivel "WARNING"). */
	protected long avisos(String trecho) {
		return log.quantos("WARNING", trecho);
	}

	protected static void aguardar(java.util.function.BooleanSupplier condicao, int segundos) {
		esperarAte(condicao, segundos);
	}

	// =================================================================================================================
	// A Central de rotina: lembretes vencidos, revisoes pendentes e as marcacoes. Tudo o mais cai na CentralFalsa (null).
	// =================================================================================================================

	public static final class RotinaFalsa {

		private static final Pattern MARCAR_LEMBRETE = Pattern.compile("/pendencias/([0-9]+)/lembrete-enviado");
		private static final Pattern MARCAR_REV = Pattern.compile("/revisoes/([^/]+)/enviada");
		private static final Pattern UMA_REV = Pattern.compile("/revisoes/([^/]+)");

		public volatile List<Object> lembretes = new ArrayList<>();
		/** Substitui o corpo inteiro do GET /pendencias/lembretes quando nao e null. */
		public volatile Object corpoLembretes;
		public final Set<Long> marcados = java.util.concurrent.ConcurrentHashMap.newKeySet();
		public final ConcurrentLinkedQueue<Resp> falhasMarcar = new ConcurrentLinkedQueue<>();
		public final ConcurrentLinkedQueue<Resp> falhasGetLembretes = new ConcurrentLinkedQueue<>();

		public volatile List<Object> pendentes = new ArrayList<>();
		public volatile Object corpoRev;
		public final Set<String> marcadas = java.util.concurrent.ConcurrentHashMap.newKeySet();
		public final ConcurrentLinkedQueue<Resp> falhasGetRev = new ConcurrentLinkedQueue<>();
		public final ConcurrentLinkedQueue<Resp> falhasMarcarRev = new ConcurrentLinkedQueue<>();
		public final Map<String, Object> porCompetencia = new java.util.concurrent.ConcurrentHashMap<>();
		public volatile Runnable aoMarcarRev;
		/** Chamado na thread do servidor, antes de responder o GET de lembretes. */
		public volatile Runnable aoListarLembretes;
		public final List<String> ordem = new CopyOnWriteArrayList<>();

		void zerar() {
			lembretes = new ArrayList<>();
			corpoLembretes = null;
			marcados.clear();
			falhasMarcar.clear();
			falhasGetLembretes.clear();
			pendentes = new ArrayList<>();
			corpoRev = null;
			marcadas.clear();
			falhasGetRev.clear();
			falhasMarcarRev.clear();
			porCompetencia.clear();
			aoMarcarRev = null;
			aoListarLembretes = null;
			ordem.clear();
		}

		Resp atender(Pedido p) {
			String rel = p.relativo();
			if (p.metodo().equals("GET") && rel.equals("/pendencias/lembretes")) {
				ordem.add("listar_lembretes");
				var antes = aoListarLembretes;
				if (antes != null) {
					antes.run();
				}
				Resp falha = falhasGetLembretes.poll();
				if (falha != null) {
					return falha;
				}
				if (corpoLembretes instanceof byte[] cru) {
					// corpo JSON escrito a mao (ex.: escape \ud800 de surrogate solto, que o Jackson nao reproduz)
					return Resp.jsonCru(200, cru);
				}
				if (corpoLembretes != null) {
					return Resp.json(200, corpoLembretes);
				}
				var itens = new ArrayList<Object>();
				for (Object i : lembretes) {
					if (!(i instanceof Map<?, ?> m && m.get("id") instanceof Number n && marcados.contains(n.longValue()))) {
						itens.add(i);
					}
				}
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("itens", itens);
				corpo.put("texto", "Lembretes");
				return Resp.json(200, corpo);
			}
			Matcher m = MARCAR_LEMBRETE.matcher(rel);
			if (p.metodo().equals("POST") && m.matches()) {
				long id = Long.parseLong(m.group(1));
				ordem.add("marcar:" + id);
				Resp falha = falhasMarcar.poll();
				if (falha != null) {
					return falha;
				}
				marcados.add(id);
				return Resp.json(200, Map.of("id", id, "texto", "ok", "status", "A_FAZER"));
			}
			if (p.metodo().equals("GET") && rel.equals("/revisoes/pendentes")) {
				ordem.add("listar_rev");
				Resp falha = falhasGetRev.poll();
				if (falha != null) {
					return falha;
				}
				if (corpoRev != null) {
					return Resp.json(200, corpoRev);
				}
				var itens = new ArrayList<Object>();
				for (Object i : pendentes) {
					if (!(i instanceof Map<?, ?> mm && marcadas.contains(String.valueOf(mm.get("competencia"))))) {
						itens.add(i);
					}
				}
				return Resp.json(200, itens);
			}
			Matcher mr = MARCAR_REV.matcher(rel);
			if (p.metodo().equals("POST") && mr.matches()) {
				String c = mr.group(1);
				ordem.add("marcar_rev:" + c);
				Resp falha = falhasMarcarRev.poll();
				if (falha != null) {
					return falha;
				}
				marcadas.add(c);
				var depois = aoMarcarRev;
				if (depois != null) {
					depois.run();
				}
				return Resp.json(200, rev(c, GERADA, TEXTO_REV, false));
			}
			Matcher u = UMA_REV.matcher(rel);
			if (p.metodo().equals("GET") && u.matches()) {
				Object achada = porCompetencia.get(u.group(1));
				if (achada == null) {
					return Resp.json(404, Map.of("erro", "revisao_inexistente", "mensagem", "Mês não fechado."));
				}
				return Resp.json(200, achada);
			}
			return null;
		}
	}
}
