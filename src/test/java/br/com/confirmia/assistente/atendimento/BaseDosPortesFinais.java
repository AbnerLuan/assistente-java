package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Ajudantes dos portes restantes da 12b (test_qa_spec06_*, test_qa_spec07_*, test_qa_revisao_final, test_revisao_final_05_07): a subida
 * ({@code _reiniciar}), as sementes de pedido, o gancho "no meio do envio" ({@code _gancho_no_envio} do Python) e o pedido pendurado
 * ({@code _pendente}).
 */
public abstract class BaseDosPortesFinais extends BaseDoAgendador {

	protected static final String PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";
	protected static final String MOTIVO = "cliente quer cancelar o pedido";
	protected static final List<String> DUAS = List.of("primeira da IA", "segunda da IA");
	/** Fios virtuais que os ganchos deixaram esperando o lock da conversa. */
	protected final List<Thread> fios = new CopyOnWriteArrayList<>();

	protected void comGrupo() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
	}

	protected List<String> aoGrupo() {
		return envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).map(Enviado::text).toList();
	}

	protected String estadoDaConversa() {
		return (String) linhaDe(convA()).get("estado");
	}

	protected void responderCom(String... textos) {
		empresa.responder("responder", Map.of("mensagens", List.of(textos)));
	}

	/** O {@code _preparar_duas}: a empresa responde duas mensagens e o cliente já escreveu e venceu o agrupamento. */
	protected long prepararDuas(Object... extra) {
		responderCom(DUAS.toArray(new String[0]));
		ligar("ia_primeiro", extra);
		clienteDizComo("oi, preciso de ajuda", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		return convA();
	}

	protected void aposEnvio(int em, Consumer<String> acao) {
		aposEnvio(CLI, em, acao);
	}

	/** Depois que a Evolution aceitou o envio número {@code em} para {@code tel} (e antes de o canal voltar, sob o lock da conversa). */
	protected void aposEnvio(String tel, int em, Consumer<String> acao) {
		var n = new AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			if (tel.equals(pedido.json().path("number").asString()) && n.incrementAndGet() == em) {
				acao.accept(id);
			}
		});
	}

	/** Roda a ação num fio virtual e espera até 1,5 s (se ela espera o lock da conversa, segue; o fio fica em {@link #fios}). */
	protected void emFio(Runnable acao) {
		var fio = Thread.ofVirtual().start(acao);
		fios.add(fio);
		try {
			fio.join(1500);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
	}

	protected void esperarFios() {
		for (Thread fio : new ArrayList<>(fios)) {
			try {
				fio.join(20_000);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
			assertThat(fio.isAlive()).isFalse();
		}
		fios.clear();
	}

	protected void webhookDoDono(String texto) {
		postar("atend-a", msg(A_JID).deMim().texto(texto).push("Eu"));
	}

	/** Pendura o provedor, cria as threads e espera o pedido entrar. */
	protected List<Thread> penduradas() {
		empresa.pendurar();
		// aguardarEntradas conta o acumulado: espera as entradas de agora além das de ciclos anteriores do teste.
		int antes = empresa.entradas();
		var tarefas = agendador.ciclo();
		assertThat(empresa.aguardarEntradas(antes + tarefas.size())).isTrue();
		return tarefas;
	}

	protected void terminar(List<Thread> tarefas) {
		empresa.liberar();
		esperar(tarefas);
	}

	/** A subida (o {@code _reiniciar}): batimento de {@code foraMin} minutos atrás (null: sem registro) e a recuperação. */
	protected int reiniciar(Double foraMin) {
		estadoDoAgendador.zerar();
		if (foraMin == null) {
			jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		}
		else {
			String vivo = LocalDateTime.parse(agora()).minusSeconds(Math.round(foraMin * 60)).toString();
			agendador.bater(vivo.length() == 16 ? vivo + ":00" : vivo);
		}
		return agendador.recuperarInterrompidos();
	}

	protected int reiniciar() {
		return reiniciar(0.0);
	}

	protected long ultimaMensagem(long conversaId) {
		return jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(conversaId).query(Long.class).single();
	}

	/** Pedido real já respondido (concluído) sem nada enviado: o processo caiu entre responder e enviar. */
	protected long respondidoSemEnvio(String jid, String acao, String pedidoId, String mensagensJson) {
		long c = conversaId(numA, jid);
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, "
				+ "mensagens_json, motivo) VALUES (?, ?, 'real', ?, ?, ?, ?, ?, ?)")
			.params(pedidoId, c, ultimaMensagem(c), agora(), agora(), acao, mensagensJson, "transferir".equals(acao) ? "cancelamento" : null)
			.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	protected Object responderEm(long conversaId) {
		return linhaDe(conversaId).get("responder_em");
	}

	protected void cadaTexto(List<Map<String, Object>> ms, List<String> esperados) {
		assertThat(ms.stream().map(m -> (String) m.get("conteudo")).toList()).isEqualTo(esperados);
	}

	protected static String json(Object o) {
		return JSON.writeValueAsString(o);
	}

	/** n mensagens da IA na última hora em outra conversa do número. */
	protected void jaRespondidas(int n, long numeroId, String instancia) {
		String jid = "5542999990077" + SUFIXO;
		clienteEm(instancia, numeroId, jid, "antes");
		long outra = conversaId(numeroId, jid);
		for (int i = 0; i < n; i++) {
			jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (?, ?, 'assistant', ?, ?, ?)")
				.params(outra, jid, "antiga " + i, agora(), "OLD" + i).update();
		}
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(outra).update();
	}

	protected void jaRespondidas(int n) {
		jaRespondidas(n, numA, "atend-a");
	}

	/** Pedido real em aberto (o processo caiu no meio): o {@code agendador._preparar} do Python. */
	protected long abertoReal(String jid, String pedidoId) {
		long c = conversaId(numA, jid);
		long ultima = ultimaMensagem(c);
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
				+ "provedor, transporte) VALUES (?, ?, 'real', ?, ?, ?, 'empresa', 'sincrono')").params(pedidoId, c, ultima, ultima, agora())
			.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	/** O número B está enviando ao mesmo cliente (segura a trava de envio do destino); o agendador de A chega, espera; roda {@code acao}; B solta. */
	protected void comTravaOcupada(Runnable acao) {
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var fim = new java.util.concurrent.CountDownLatch(1);
		var b = Thread.ofVirtual().start(() -> travas.comTrava(CLI, numB, "mensagem de B ao mesmo cliente", () -> {
			segurando.countDown();
			try {
				fim.await(30, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		esperarLatch(segurando);
		var tarefas = agendador.ciclo();
		esperarAte(() -> locks.ocupado(numA, CLI), 15);
		dormir(150);
		try {
			acao.run();
		}
		finally {
			fim.countDown();
		}
		esperar(tarefas);
		try {
			b.join(20_000);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
		esperarFios();
	}

	// --- realertas e transferências (spec 07) ---

	protected void comGrupo(String grupo, int alertaMin) {
		config(numA, "grupo_interno_jid", grupo, "alerta_sem_resposta_min", alertaMin);
	}

	protected void comGrupo(int alertaMin) {
		comGrupo(GRUPO_INTERNO, alertaMin);
	}

	protected long transferirPelaEmpresa(String motivo) {
		empresa.responder("transferir", Map.of("motivo", motivo));
		ligar("ia_primeiro");
		cicloCom("quero cancelar meu pedido", "Maria");
		return convA();
	}

	protected long transferirPelaEmpresa() {
		return transferirPelaEmpresa(MOTIVO);
	}

	protected void falhar() {
		empresa.handler = EmpresaDeTeste.erro("http_5xx", 500);
	}

	protected void mensagemECiclo(String texto) {
		cicloCom(texto, "Maria");
	}

	/** O laço de realertas rodando a cada {@code passoS} por {@code minutos}; devolve {momento, texto} de cada envio ao grupo. */
	protected List<String[]> passarMinutos(int minutos, int passoS) {
		var vistos = new ArrayList<String[]>();
		for (int i = 0; i < minutos * 60 / passoS; i++) {
			relogio.avancar(java.time.Duration.ofSeconds(passoS));
			int antes = aoGrupo().size();
			realertas.realertar();
			var depois = aoGrupo();
			for (String texto : depois.subList(antes, depois.size())) {
				vistos.add(new String[] { agora(), texto });
			}
		}
		return vistos;
	}

	protected List<String[]> passarMinutos(int minutos) {
		return passarMinutos(minutos, 60);
	}

	protected static double minutosEntre(String a, String b) {
		return java.time.Duration.between(LocalDateTime.parse(a), LocalDateTime.parse(b)).toSeconds() / 60.0;
	}

	protected static void espacados(List<String[]> vistos, double prazo) {
		for (int i = 1; i < vistos.size(); i++) {
			assertThat(minutosEntre(vistos.get(i - 1)[0], vistos.get(i)[0])).isGreaterThanOrEqualTo(prazo);
		}
	}

	/** A fila de quem aguarda um atendente (a consulta da rota /aguardando, da spec 14, sem o JSON). */
	protected List<Long> fila() {
		return jdbc.sql("SELECT a.conversa_id FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id WHERE "
				+ "a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL AND c.numero_id = ? ORDER BY a.aguardando_humano_desde")
			.param(numA).query(Long.class).list();
	}

	/** Uma subida do agendador: recuperação e avisos das transferências recuperadas. */
	protected void subir() {
		agendador.recuperarInterrompidos();
		agendador.avisarRecuperadas();
	}

	/** O motivo (do provedor ou das automáticas) é da equipe: nunca vai a um jid que não é grupo. */
	protected void nenhumMotivoAoCliente(String... motivos) {
		var proibidos = new ArrayList<String>(List.of("limite de respostas por hora", "falhas seguidas do sistema da empresa",
				"muitas respostas automáticas seguidas", "limite_hora", "erro_ia", "muitos_turnos", "sem_telefone"));
		for (String m : motivos) {
			if (m != null && !m.isEmpty()) {
				proibidos.add(m);
			}
		}
		for (var e : envios()) {
			if (e.number().endsWith("@g.us")) {
				continue;
			}
			for (String m : proibidos) {
				assertThat(e.text()).as(e.number() + " " + m).doesNotContain(m);
			}
		}
	}

	/** Segura o lock do grupo (o aviso à equipe o espera), roda um ciclo, espera a transferência gravar e roda {@code noMeio}. */
	protected long transferirSegurandoOGrupo(Runnable noMeio) {
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		ligar("ia_primeiro");
		clienteDizComo("quero cancelar meu pedido", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		long c = convA();
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var fim = new java.util.concurrent.CountDownLatch(1);
		var dono = Thread.ofVirtual().start(() -> locks.comLock(numA, GRUPO_INTERNO, () -> {
			segurando.countDown();
			try {
				fim.await(30, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		esperarLatch(segurando);
		var tarefas = agendador.ciclo();
		esperarAte(() -> "humano".equals(estadoDaConversa()), 15);
		dormir(150);
		try {
			noMeio.run();
		}
		finally {
			fim.countDown();
		}
		esperar(tarefas);
		try {
			dono.join(20_000);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
		esperarFios();
		return c;
	}

	/**
	 * Roda um ciclo e "derruba o processo" (o stop() com prazo curto) com o POST ao cliente em curso: a falsa registrou o envio (a Evolution
	 * pode ter entregue) e segura a resposta. {@code durante} roda no meio do POST. Exige a propriedade espera-envio-no-desligamento curta.
	 */
	protected void caiNoEnvioAoCliente(Runnable durante) {
		var preso = new java.util.concurrent.atomic.AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			if (CLI.equals(pedido.json().path("number").asString()) && preso.incrementAndGet() == 1) {
				if (durante != null) {
					durante.run();
				}
				dormir(3500);
			}
		});
		var tarefas = agendador.ciclo();
		esperarAte(() -> preso.get() > 0, 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		evo.antesDeResponderSendText(null);
		estadoDoAgendador.zerar();
	}
}
