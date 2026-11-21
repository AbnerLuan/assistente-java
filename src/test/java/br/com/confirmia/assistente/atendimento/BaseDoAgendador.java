package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import br.com.confirmia.assistente.agentes.EsperaDeTeste;
import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.nucleo.LocksDeConversa;

/**
 * Base dos testes da spec 12b com o provedor EMPRESA (a fixture {@code empresa} do Python vira a {@link EmpresaDeTeste}). A
 * Anthropic falsa continua sentinela: nenhum teste desta base pede nada a ela (CA12.26). Os testes chamam
 * {@link Agendador#ciclo()} e esperam as threads criadas, no papel do {@code rodar_agendador} do Python; o "digitando" é a
 * {@link EsperaDoDigitandoDeTeste}. Tempo pelo RelogioDeTeste (segunda-feira 2026-10-12T10:00 em São Paulo, 8 s de agrupamento).
 */
@Import(BaseDoAgendador.Duplos12b.class)
public abstract class BaseDoAgendador extends BaseDoAtendimento {

	@TestConfiguration
	public static class Duplos12b {

		@Bean
		@Primary
		EsperaDoDigitandoDeTeste esperaDoDigitando(LocksDeConversa locks) {
			return new EsperaDoDigitandoDeTeste(locks);
		}

		@Bean
		@Primary
		EsperaDeTeste esperaDoClienteAnthropic() {
			return new EsperaDeTeste();
		}
	}

	@Autowired
	protected Agendador agendador;
	@Autowired
	protected EstadoDoAgendador estadoDoAgendador;
	@Autowired
	protected MontagemDoPedido montagem;
	@Autowired
	protected ProvedorDoAtendimento provedorAtendimento;
	@Autowired
	protected EsperaDoDigitandoDeTeste digitando;
	@Autowired
	protected EsperaDeTeste esperaDaNuvem;
	@Autowired
	protected br.com.confirmia.assistente.nucleo.Monotonico monotonico;

	@BeforeEach
	void prepararAgendador() {
		// Sexta-feira 2026-10-16 14:30 em São Paulo, o INICIO dos testes Python do atendimento (specs 05/06/07)
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 16, 14, 30, 0));
		PonteDasFalsas.nuvemZerar();
		estadoDoAgendador.zerar();
		if (empresa != null) {
			empresa.zerar();
			empresa.monotonico = monotonico;
		}
		digitando.zerar();
		esperaDaNuvem.zerar();
		evo.zerar();
		evo.instancia("atend-a", "open", A_JID);
		evo.instancia("atend-b", "open", B_JID);
	}

	// --- o rodar_agendador ---

	/** Um ciclo do agendador, esperando as tarefas que ele criou. Devolve quantas criou. */
	protected int rodarAgendador() {
		List<Thread> criadas = agendador.ciclo();
		esperar(criadas);
		return criadas.size();
	}

	protected static void esperar(List<Thread> threads) {
		for (Thread t : threads) {
			try {
				t.join(Duration.ofSeconds(60));
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(interrompida);
			}
			assertThat(t.isAlive()).as("a tarefa do agendador travou").isFalse();
		}
	}

	protected void vencer(long segundos) {
		relogio.avancar(Duration.ofSeconds(segundos));
	}

	/** Os 9 s do vencer padrão (agrupamento de 8 s). */
	protected void vencer() {
		vencer(9);
	}

	/** Um ciclo e quantos pedidos a empresa recebeu por ele. */
	protected int pedidosNovos() {
		int antes = empresa.quantos();
		rodarAgendador();
		return empresa.quantos() - antes;
	}

	// --- ajudantes de banco ---

	protected void ligar(String modo, Object... extra) {
		ligar(numA, modo, extra);
	}

	protected void ligar(long numeroId, String modo, Object... extra) {
		var pares = new Object[extra.length + 2];
		pares[0] = "modo";
		pares[1] = modo;
		System.arraycopy(extra, 0, pares, 2, extra.length);
		config(numeroId, pares);
	}

	protected void ligarSombra(Object... extra) {
		ligar("sombra", extra);
	}

	protected List<Map<String, Object>> pedidos() {
		return jdbc.sql("SELECT * FROM atendimento_pedido WHERE conversa_id IN (SELECT id FROM conversa WHERE jid <> ?) ORDER BY id")
			.param("5500000000098" + SUFIXO).query().listOfRows();
	}

	protected List<Map<String, Object>> pedidosDe(long conversaId) {
		return jdbc.sql("SELECT * FROM atendimento_pedido WHERE conversa_id = ? ORDER BY id").param(conversaId).query().listOfRows();
	}

	protected long convA() {
		return conversaId(numA, CLI);
	}

	protected Object campo(Map<String, Object> linha, String coluna) {
		return linha.get(coluna);
	}

	protected String agora() {
		return java.time.LocalDateTime.ofInstant(relogio.instant(), br.com.confirmia.assistente.nucleo.RelogioDeTeste.ZONA)
			.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
			.format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss"));
	}

	/** Os textos enviados ao jid pela Evolution falsa (sendText). */
	protected List<String> enviadasAo(String jid) {
		return envios().stream().filter(e -> jid.replace(SUFIXO, "").equals(e.number()) || jid.equals(e.number())).map(Enviado::text)
			.toList();
	}

	/** Os pedidos de presença (sendPresence) da Evolution falsa: "instância|número". */
	protected List<String> presencas() {
		return evo.chamadas("presence").stream()
			.map(p -> p.caminho().substring(p.caminho().lastIndexOf('/') + 1) + "|" + p.json().path("number").asString()).toList();
	}

	protected void esperarLatch(CountDownLatch latch) {
		try {
			assertThat(latch.await(15, TimeUnit.SECONDS)).isTrue();
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
	}

	// --- mensagens e conversas ---

	protected static final String HOJE = "2026-10-16";

	@SuppressWarnings("unchecked")
	protected static Map<String, Object> mapa(Object o) {
		return (Map<String, Object>) o;
	}

	@SuppressWarnings("unchecked")
	protected static List<Map<String, Object>> lista(Object o) {
		return (List<Map<String, Object>>) o;
	}

	/** O cliente diz algo com o pushName dado (nome do WhatsApp). */
	protected void clienteDizComo(String texto, String nome) {
		postar("atend-a", msg(CLI).texto(texto).push(nome));
	}

	/** Mensagem do cliente num número e jid, esperando a gravação. */
	protected void clienteEm(String instancia, long numeroId, String jid, String texto) {
		int antes = mensagensDe(numeroId, jid).size();
		postar(instancia, msg(jid).texto(texto));
		esperarMensagens(numeroId, jid, antes + 1);
	}

	/** O cliente diz e espera gravar (padrão: atend-a / CLI). */
	protected void cliente(String texto) {
		clienteEm("atend-a", numA, CLI, texto);
	}

	/** O atendente diz pelo celular e espera gravar. */
	protected void atendente(String texto) {
		int antes = mensagensDe(numA, CLI).size();
		atendenteDiz(texto);
		esperarMensagens(numA, CLI, antes + 1);
	}

	/** Insere uma mensagem direto no banco e devolve o id. */
	protected long inserirMensagem(String jid, String papel, String conteudo, long numeroId, String criadoEm) {
		long c = conversaId(numeroId, jid);
		semearMensagem(c, papel, conteudo, criadoEm == null ? agora() : criadoEm);
		return jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
	}

	protected List<Map<String, Object>> mensagensDaConversa() {
		return mensagensDe(numA, CLI);
	}

	protected Map<String, Object> pedidoUnico() {
		var p = pedidos();
		assertThat(p).hasSize(1);
		return p.getFirst();
	}

	protected static String texto(Object o) {
		return o == null ? null : String.valueOf(o);
	}

	// --- uso (custos) ---

	protected List<Map<String, Object>> usos() {
		return jdbc.sql("SELECT * FROM uso ORDER BY id").query().listOfRows();
	}

	protected void semearUso(long conversaId, String jid, double custo, String tipo, String criadoEm) {
		jdbc.sql("INSERT INTO uso (conversa_id, jid, modelo, tipo, custo_usd, criado_em) VALUES (?, ?, 'modelo-falso', ?, ?, ?)")
			.params(conversaId, jid, tipo, custo, criadoEm).update();
	}

	/** O limite diário da conversa (coluna de conversa). */
	protected void limiteDaConversa(long conversaId, Double limite) {
		jdbc.sql("UPDATE conversa SET limite_diario_usd = ? WHERE id = ?").params(limite, conversaId).update();
	}

	/** O cliente diz e o agendador roda um ciclo depois do agrupamento (o ciclo_com do Python). */
	protected int cicloCom(String texto) {
		cliente(texto);
		vencer();
		return rodarAgendador();
	}

	protected int cicloCom(String texto, String nome) {
		int antes = mensagensDaConversa().size();
		postar("atend-a", msg(CLI).texto(texto).push(nome));
		esperarMensagens(numA, CLI, antes + 1);
		vencer();
		return rodarAgendador();
	}
}
