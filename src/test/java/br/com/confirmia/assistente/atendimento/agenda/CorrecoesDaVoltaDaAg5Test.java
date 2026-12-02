package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.DadosIniciaisDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;

/**
 * QA da AG5, segunda volta: prova (e tenta quebrar) os achados corrigidos nos commits 9fbb3277, c2365356, 97c887fe e 3aa906ce. Achado 2: a recusa do envio; 3: a conversa em número
 * parado ou fora da agenda; 6: as falhas seguidas zeradas ao pausar; 7: o wa_msg_id do aviso ao grupo; 14: a falha do registro depois do POST; 4: o {dia} do lembrete; 17: o teto sem a
 * resposta da agenda. A Evolution é a falsa do loopback; a recusa do envio é injetada por um spy do {@link EnvioNaConversa} (nenhum WhatsApp real).
 */
class CorrecoesDaVoltaDaAg5Test extends BaseDaConfirmacao {

	@Autowired
	PercursoDosClientes percurso;
	@Autowired
	PortaoDaAgenda portao;
	@Autowired
	ConsultasDaAgenda consultas;
	@Autowired
	EnviosDaAgenda enviosDaAgenda;
	@Autowired
	FreiosDaAgenda freios;
	@Autowired
	EnvioDoCompromisso envioDoCompromisso;
	@Autowired
	AvisosDoDia avisos;
	@Autowired
	ConversaParaOEnvio conversas;
	@Autowired
	NumerosDoAgendador numeros;
	@Autowired
	PropriedadesDasTarefasDoAtendimento tarefas;
	@Autowired
	EnvioNaConversa envioNaConversa;
	@Autowired
	ElegibilidadeDoContato elegibilidade;
	@Autowired
	DadosIniciaisDaAgenda dados;
	@Autowired
	AvisoAoGrupoDaAgenda grupo;

	// --- apoio ---

	private LacoDaConfirmacao lacoCom(EnvioDoCompromisso envio) {
		return new LacoDaConfirmacao(percurso, portao, consultas, enviosDaAgenda, freios, envio, avisos, conversas, numeros, relogio, tarefas);
	}

	private EnvioDoCompromisso envioCom(EnvioNaConversa envioDaConversa, EstadoDaConversa estadoDaConversa) {
		return new EnvioDoCompromisso(consultas, enviosDaAgenda, operacoesDaAgenda, envioDaConversa, estadoDaConversa, conversas, elegibilidade, freios, portao,
				dados,
				(Clock) relogio);
	}

	private int voltaCom(LacoDaConfirmacao l, long segundos) {
		relogio.avancar(Duration.ofSeconds(segundos));
		return l.voltarEmCadaCliente();
	}

	private Compromisso lido(long id) {
		return consultas.compromisso(id).compromisso();
	}

	private void pararONumero(long numeroId) {
		semearAg("UPDATE numero SET status = 'desconectado' WHERE id = " + numeroId);
	}

	private void religarONumero(long numeroId) {
		semearAg("UPDATE numero SET status = 'conectado' WHERE id = " + numeroId);
	}

	private static Instant em(ZoneId zona, int ano, int mes, int dia, int hora, int minuto) {
		return LocalDateTime.of(ano, mes, dia, hora, minuto).atZone(zona).toInstant();
	}

	private long linhasEmAgendaEnvio() {
		return contarDaAgenda("agenda_envio");
	}

	private static Logger raiz() {
		return (Logger) org.slf4j.LoggerFactory.getLogger("br.com.confirmia");
	}

	// --- achado 2: a recusa do envio ---

	@Test
	void qa_ag5_achado2_conversa_nao_autorizada_de_verdade_vira_pulada_com_o_codigo_a_volta_segue_e_nunca_tenta_de_novo() {
		long ruim = conversaDe(CLI, "Ana");
		long boa = conversaDe(CLI2, "Beto");
		long c1 = compromisso("Ana", null, ruim, sexta(9, 0), "marcado");
		long c2 = compromisso("Beto", null, boa, sexta(10, 0), "marcado");
		semearAg("UPDATE conversa SET autorizada = false WHERE id = " + ruim);
		assertThat(laco.voltarEmCadaCliente()).as("a recusa não gasta a vez: o seguinte sai na mesma volta").isEqualTo(1);
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c1, "confirmacao")).isEqualTo("conversa_nao_autorizada");
		assertThat(estadoDoEnvio(c2, "confirmacao")).isEqualTo("enviada");
		for (int i = 0; i < 6; i++) {
			passarEVoltar(200);
		}
		assertThat(enviadasAo(CLI)).as("nunca tenta de novo").isEmpty();
		assertThat(linhasDeEnvio(c1, "confirmacao")).hasSize(1);
		assertThat(eventosDoSistema(c1, "confirmacao_pedida")).isZero();
		assertThat(enviadasAo(CLI2)).hasSize(1);
	}

	@Test
	void qa_ag5_achado2_cada_codigo_de_recusa_menos_ocupada_e_indisponivel_fica_pulado_com_o_proprio_codigo_e_nao_volta() {
		var codigos = List.of("conversa_nao_autorizada", "limite", "nao_enviada", "em_andamento", "chave_reutilizada");
		var conversaDoCodigo = new java.util.HashMap<Long, String>();
		var ids = new ArrayList<Long>();
		for (int i = 0; i < codigos.size(); i++) {
			String jid = "554299999" + String.format("%04d", i) + SUFIXO;
			long conversa = conversaDe(jid, "P" + i);
			conversaDoCodigo.put(conversa, codigos.get(i));
			ids.add(compromisso("P" + i, null, conversa, sexta(9 + i, 0), "marcado"));
		}
		var falso = spy(envioNaConversa);
		doAnswer(inv -> {
			throw new EnvioNaConversa.Recusa(conversaDoCodigo.get((Long) inv.getArgument(0)));
		}).when(falso).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		var l = lacoCom(envioCom(falso, estado));
		assertThat(l.voltarEmCadaCliente()).isZero();
		verify(falso, times(codigos.size())).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		for (int i = 0; i < codigos.size(); i++) {
			assertThat(estadoDoEnvio(ids.get(i), "confirmacao")).isEqualTo("pulada");
			assertThat(motivoDoEnvio(ids.get(i), "confirmacao")).isEqualTo(codigos.get(i));
		}
		for (int i = 0; i < 5; i++) {
			voltaCom(l, 200);
		}
		verify(falso, times(codigos.size())).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		assertThat(envios()).isEmpty();
	}

	@Test
	void qa_ag5_achado2_conversa_ocupada_nao_reserva_nada_e_a_proxima_volta_tenta_de_novo() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var falso = spy(envioNaConversa);
		doThrow(new EnvioNaConversa.Recusa("conversa_ocupada")).doCallRealMethod().when(falso).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		var l = lacoCom(envioCom(falso, estado));
		assertThat(l.voltarEmCadaCliente()).isZero();
		assertThat(linhasEmAgendaEnvio()).as("ocupada não é pulada nem reservada").isZero();
		assertThat(envios()).isEmpty();
		assertThat(voltaCom(l, 200)).as("a volta seguinte envia de verdade").isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(eventosDoSistema(c, "confirmacao_pedida")).isEqualTo(1);
		assertThat(voltaCom(l, 200)).isZero();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	@Test
	void qa_ag5_achado2_numero_indisponivel_encerra_a_volta_sem_reservar_e_o_compromisso_continua_valendo() {
		long c1 = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(9, 0), "marcado");
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(10, 0), "marcado");
		var falso = spy(envioNaConversa);
		doThrow(new EnvioNaConversa.Recusa("numero_indisponivel")).doCallRealMethod().when(falso).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		var l = lacoCom(envioCom(falso, estado));
		l.voltarEmCadaCliente();
		verify(falso, times(1)).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		assertThat(linhasEmAgendaEnvio()).as("nada reservado nem pulado: o número saiu do ar").isZero();
		assertThat(envios()).isEmpty();
		assertThat(voltaCom(l, 200)).isEqualTo(1);
		assertThat(estadoDoEnvio(c1, "confirmacao")).as("o primeiro continua primeiro e sai quando o número volta").isEqualTo("enviada");
		assertThat(estadoDoEnvio(c2, "confirmacao")).isNull();
	}

	// --- achado 3: a conversa em número parado ou fora da agenda ---

	@Test
	void qa_ag5_achado3_conversa_de_numero_parado_e_temporario_o_alvo_segue_sendo_ele_e_nada_e_gravado() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		long conversaDaA = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversaDaA, sexta(10, 0), "marcado");
		pararONumero(numA);
		var lista = List.of(numA, numB);
		// C2 (terceira volta): número parado ou desconectado é temporário; a conversa continua sendo do A e o B não a recebe
		assertThat(conversas.resolver(lido(c), lista).alvo().numeroId()).isEqualTo(numA);
		assertThat(conversas.numeroDe(lido(c), lista)).as("a conversa não é entregue a outro número enquanto o dela existir").isEqualTo(numA);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(linhasDeEnvio(c, "confirmacao")).as("nada é gravado enquanto o número está parado").isEmpty();
		assertThat(envios()).as("nunca pelo número B para a conversa do A").isEmpty();
		religarONumero(numA);
		assertThat(passarEVoltar(200)).as("ao religar, sai pelo número da conversa").isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}

	@Test
	void qa_ag5_achado3_conversa_de_numero_nao_apontado_para_a_agenda_fica_pulada_sem_numero() {
		long conversaDaB = semearConversa(numB, CLI2, "Beto", "ia");
		long c = compromisso("Beto", null, conversaDaB, sexta(10, 0), "marcado");
		assertThat(conversas.resolver(lido(c), List.of(numA)).motivo()).isEqualTo(ConversaParaOEnvio.SEM_NUMERO);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(motivoDoEnvio(c, "confirmacao")).isEqualTo("sem_numero");
		assertThat(envios()).isEmpty();
	}

	@Test
	void qa_ag5_achado3_numero_da_conversa_parado_sozinho_na_agenda_nada_e_pulado_e_ao_religar_sai() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		pararONumero(numA);
		for (int i = 0; i < 3; i++) {
			assertThat(passarEVoltar(200)).isZero();
		}
		assertThat(linhasEmAgendaEnvio()).as("com o único número parado a volta nem começa").isZero();
		religarONumero(numA);
		assertThat(passarEVoltar(200)).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}

	@Test
	void qa_ag5_achado3_numero_de_sem_conversa_cai_no_primeiro_de_pe_e_sem_nenhum_de_pe_no_primeiro_da_lista() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		long c = compromisso("Eva", "5531988880001", null, sexta(10, 0), "marcado");
		assertThat(conversas.numeroDe(lido(c), List.of(numA, numB))).isEqualTo(numA);
		pararONumero(numA);
		assertThat(conversas.numeroDe(lido(c), List.of(numA, numB))).isEqualTo(numB);
		assertThat(conversas.resolver(lido(c), List.of(numA, numB)).alvo().numeroId()).isEqualTo(numB);
		pararONumero(numB);
		assertThat(conversas.numeroDe(lido(c), List.of(numA, numB))).as("sem nenhum de pé, o primeiro da lista").isEqualTo(numA);
		assertThat(conversas.resolver(lido(c), List.of(numA, numB)).motivo()).isEqualTo(ConversaParaOEnvio.SEM_NUMERO);
	}

	// --- achado 6: falhas seguidas zeradas ao pausar ---

	private Integer falhasSeguidas(long numeroId) {
		return jdbc.sql("SELECT falhas_seguidas FROM agenda_envio_numero WHERE numero_id = ?").param(numeroId).query(Integer.class).single();
	}

	@Test
	void qa_ag5_achado6_falhas_seguidas_zeram_ao_pausar_e_uma_falha_depois_da_pausa_nao_pausa_de_novo() {
		Instant t0 = relogio.instant();
		Instant proximo = t0.plusSeconds(60);
		Instant pausaAte = t0.plus(Duration.ofHours(1));
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, proximo, 3, pausaAte);
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, proximo, 3, pausaAte);
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).isNull();
		assertThat(falhasSeguidas(numA)).isEqualTo(2);
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, proximo, 3, pausaAte);
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).isEqualTo(pausaAte);
		assertThat(falhasSeguidas(numA)).as("pausou: o contador volta a zero").isZero();
		// uma hora e meia depois: uma falha só não pausa de novo
		Instant outra = t0.plus(Duration.ofMinutes(90)).plus(Duration.ofHours(1));
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, proximo, 3, outra);
		assertThat(falhasSeguidas(numA)).isEqualTo(1);
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).as("nenhuma pausa nova: fica a antiga, que já passou").isEqualTo(pausaAte);
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, proximo, 3, outra);
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).isEqualTo(pausaAte);
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, proximo, 3, outra);
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).as("a terceira falha seguida pausa de novo").isEqualTo(outra);
		assertThat(falhasSeguidas(numA)).isZero();
	}

	@Test
	void qa_ag5_achado6_um_sucesso_zera_as_falhas_e_limpa_a_pausa_e_o_limite_de_uma_falha_pausa_na_primeira() {
		Instant t0 = relogio.instant();
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, t0, 3, t0.plusSeconds(3600));
		enviosDaAgenda.registrarDesfechoDoNumero(numA, false, t0, 3, t0.plusSeconds(3600));
		enviosDaAgenda.registrarDesfechoDoNumero(numA, true, t0, 3, t0.plusSeconds(3600));
		assertThat(falhasSeguidas(numA)).isZero();
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).isNull();
	}

	@Test
	void qa_ag5_achado6_limite_de_uma_falha_pausa_ja_na_primeira_mesmo_sem_linha_previa_do_numero() {
		Instant t0 = relogio.instant();
		enviosDaAgenda.registrarDesfechoDoNumero(numB, false, t0, 1, t0.plusSeconds(100));
		assertThat(enviosDaAgenda.ritmoDoNumero(numB).pausadoAte()).as("limite 1: a primeira falha pausa").isEqualTo(t0.plusSeconds(100));
		assertThat(falhasSeguidas(numB)).isZero();
	}

	@Test
	void qa_ag5_achado6_na_volta_depois_da_pausa_uma_falha_da_evolution_nao_pausa_o_numero_de_novo() {
		for (int i = 0; i < 6; i++) {
			compromisso("Pessoa " + i, null, conversaDe("554299988" + String.format("%04d", i) + SUFIXO, "P" + i), sexta(9 + i, 0), "marcado");
		}
		evo.falhar("sendtext", "500");
		for (int i = 0; i < 3; i++) {
			assertThat(passarEVoltar(200)).isEqualTo(1);
		}
		int pedidos = evo.chamadas("sendtext").size();
		assertThat(passarEVoltar(200)).as("pausado por uma hora").isZero();
		assertThat(evo.chamadas("sendtext")).hasSize(pedidos);
		relogio.avancar(Duration.ofMinutes(61));
		assertThat(laco.voltarEmCadaCliente()).as("depois da pausa tenta (e a Evolution ainda falha: uma só falha)").isEqualTo(1);
		assertThat(evo.chamadas("sendtext")).hasSize(pedidos + 1);
		assertThat(passarEVoltar(200)).as("uma falha depois da pausa não pausa de novo: tenta outra vez").isEqualTo(1);
		assertThat(evo.chamadas("sendtext")).hasSize(pedidos + 2);
	}

	// --- achado 7: wa_msg_id do aviso ao grupo ---

	private long eventoDe(long compromissoId) {
		return jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (?, 'criado', 'ia', now()) RETURNING id").param(compromissoId)
				.query(Long.class)
				.single();
	}

	private List<Map<String, Object>> linhasDoAviso(long eventoId, String tipo) {
		return jdbc.sql("SELECT estado, wa_msg_id FROM agenda_envio WHERE evento_id = ? AND tipo = ?").params(eventoId, tipo).query().listOfRows();
	}

	@Test
	void qa_ag5_achado7_o_aviso_ao_grupo_grava_o_wa_msg_id_ao_concluir_e_o_mesmo_evento_nao_duplica() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long evento = eventoDe(c);
		assertThat(grupo.avisar(evento, numA, "Marcado pela IA: Corte")).isEqualTo("enviada");
		var linhas = linhasDoAviso(evento, "aviso_da_equipe");
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst().get("estado")).isEqualTo("enviada");
		assertThat((String) linhas.getFirst().get("wa_msg_id")).as("o wa_msg_id do POST fica na reserva").isNotBlank();
		assertThat(grupo.avisar(evento, numA, "Marcado pela IA: Corte")).isEqualTo(MensagemAoContatoDaAgenda.PULADA);
		assertThat(grupo.avisar(evento, numA, "outro texto qualquer")).as("o texto não muda a chave: um aviso por evento")
				.isEqualTo(MensagemAoContatoDaAgenda.PULADA);
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		assertThat(linhasDoAviso(evento, "aviso_da_equipe")).hasSize(1);
		// o aviso do limite do mesmo evento é outra chave
		assertThat(grupo.avisar(evento, numA, EnviosDaAgenda.AVISO_DO_LIMITE, "limite do dia")).isEqualTo("enviada");
		assertThat((String) linhasDoAviso(evento, EnviosDaAgenda.AVISO_DO_LIMITE).getFirst().get("wa_msg_id")).isNotBlank();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(2);
	}

	@Test
	void qa_ag5_achado7_dois_fios_avisando_o_mesmo_evento_mandam_um_so_e_a_falha_da_evolution_deixa_o_wa_msg_id_nulo() throws Exception {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long evento = eventoDe(c);
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(4);
		var enviadas = new java.util.concurrent.atomic.AtomicInteger();
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 4; i++) {
				Runnable tarefa = ContextoDoCliente.propagar(() -> {
					try {
						largada.await();
					}
					catch (InterruptedException interrompida) {
						Thread.currentThread().interrupt();
						return;
					}
					if ("enviada".equals(grupo.avisar(evento, numA, "Marcado pela IA: Corte"))) {
						enviadas.incrementAndGet();
					}
				});
				futuros.add(pool.submit(tarefa));
			}
			largada.countDown();
			for (var f : futuros) {
				f.get(60, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(enviadas.get()).as("só quem reservou envia").isEqualTo(1);
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		// a Evolution fora do ar: a reserva fecha sem wa_msg_id
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(11, 0), "marcado");
		long evento2 = eventoDe(c2);
		evo.falhar("sendtext", "500");
		String desfecho = grupo.avisar(evento2, numA, "Marcado pela IA: outro");
		assertThat(desfecho).isIn("incerta", "falhou");
		var linhas = linhasDoAviso(evento2, "aviso_da_equipe");
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst().get("wa_msg_id")).isNull();
		assertThat(linhas.getFirst().get("estado")).isEqualTo(desfecho);
		evo.curar("sendtext");
		assertThat(grupo.avisar(evento2, numA, "Marcado pela IA: outro")).as("a reserva já existe: nunca se reenvia")
				.isEqualTo(MensagemAoContatoDaAgenda.PULADA);
	}

	// --- achado 14: falha em registrarMensagemDaAgenda depois do POST ---

	private EstadoDaConversa estadoQueQuebra() {
		var quebrado = mock(EstadoDaConversa.class);
		doThrow(new IllegalStateException("TEXTO-SECRETO-QA " + CLI + " Confirmando seu horario")).when(quebrado).registrarMensagemDaAgenda(any(), anyString(),
				any(),
				anyString());
		return quebrado;
	}

	private String logCompleto(ListAppender<ILoggingEvent> anexo) {
		var linhas = new ArrayList<String>();
		for (ILoggingEvent e : new ArrayList<>(anexo.list)) {
			linhas.add(e.getFormattedMessage() + (e.getThrowableProxy() == null ? "" : "\n" + ThrowableProxyUtil.asString(e.getThrowableProxy())));
		}
		return String.join("\n", linhas);
	}

	@Test
	void qa_ag5_achado14_falha_no_registro_da_conversa_depois_do_post_grava_o_evento_nao_reenvia_e_o_log_so_leva_a_classe() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var anexo = new ListAppender<ILoggingEvent>();
		anexo.start();
		var logger = raiz();
		Level antes = logger.getLevel();
		logger.setLevel(Level.ALL);
		logger.addAppender(anexo);
		try {
			var l = lacoCom(envioCom(envioNaConversa, estadoQueQuebra()));
			assertThat(l.voltarEmCadaCliente()).isEqualTo(1);
			assertThat(enviadasAo(CLI)).as("o POST saiu").hasSize(1);
			assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
			assertThat(linhasDeEnvio(c, "confirmacao").getFirst().get("wa_msg_id")).isNotNull();
			assertThat(eventosDoSistema(c, "confirmacao_pedida")).as("o evento é gravado mesmo sem o registro na conversa").isEqualTo(1);
			for (int i = 0; i < 5; i++) {
				voltaCom(l, 200);
			}
			assertThat(enviadasAo(CLI)).as("nenhuma segunda confirmação na volta seguinte").hasSize(1);
			assertThat(linhasDeEnvio(c, "confirmacao")).hasSize(1);
			assertThat(eventosDoSistema(c, "confirmacao_pedida")).isEqualTo(1);
		}
		finally {
			logger.detachAppender(anexo);
			logger.setLevel(antes);
		}
		String tudo = logCompleto(anexo);
		assertThat(tudo).as("o log enxerga a falha (só a classe da exceção)").contains("IllegalStateException");
		assertThat(tudo).doesNotContain("TEXTO-SECRETO-QA").doesNotContain("Confirmando seu horario").doesNotContain("5542999990001").doesNotContain("Oi, Ana")
				.doesNotContain("at br.com.");
	}

	@Test
	void qa_ag5_achado14_o_mesmo_vale_para_o_lembrete_o_evento_lembrete_enviado_e_gravado() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(14, 0), "confirmado");
		sextaAs(12, 0);
		var l = lacoCom(envioCom(envioNaConversa, estadoQueQuebra()));
		assertThat(l.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
		assertThat(eventosDoSistema(c, "lembrete_enviado")).isEqualTo(1);
		for (int i = 0; i < 4; i++) {
			voltaCom(l, 200);
		}
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(eventosDoSistema(c, "lembrete_enviado")).isEqualTo(1);
	}

	// --- achado 4: {dia} do lembrete na véspera e perto da meia-noite ---

	@Test
	void qa_ag5_achado4_lembrete_com_24_h_de_antecedencia_diz_amanha_e_nao_hoje() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 1440, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "confirmado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 10, 0, 0));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
		assertThat(enviadasAo(CLI).getFirst()).isEqualTo("Lembrete: seu horário de Corte é amanhã, sexta, 16/10 às 10:00. Até já!");
	}

	@Test
	void qa_ag5_achado4_compromisso_logo_depois_da_meia_noite_com_envio_as_08_da_vespera_diz_amanha() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 1440, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(0, 10), "confirmado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 8, 0, 0));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
		assertThat(enviadasAo(CLI).getFirst()).contains("é amanhã, sexta, 16/10 às 00:10").doesNotContain("hoje");
	}

	@Test
	void qa_ag5_achado4_fuso_da_agenda_com_data_diferente_da_utc_o_dia_e_o_do_fuso() {
		var toquio = ZoneId.of("Asia/Tokyo");
		semearAg("UPDATE agenda SET fuso = 'Asia/Tokyo', lembrete_min_antes = 960, confirmacao_ativa = false WHERE id = 1");
		// agora: quinta 08:00 em Tóquio (quarta 23:00 UTC); início: quinta 23:50 em Tóquio (quinta 14:50 UTC): no fuso da agenda é "hoje", na UTC seria "amanhã"
		relogio.definir(em(toquio, 2026, 10, 15, 8, 0));
		long c = compromissoCriadoEm("Ana", null, conversaDe(CLI, "Ana"), em(toquio, 2026, 10, 15, 23, 50), "confirmado", em(toquio, 2026, 10, 10, 8, 0));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
		assertThat(enviadasAo(CLI).getFirst()).isEqualTo("Lembrete: seu horário de Corte é hoje às 23:50. Até já!");
	}

	// --- achado 17: o teto não conta a resposta da agenda ---

	@Test
	void qa_ag5_achado17_o_teto_conta_so_as_mensagens_ativas_ao_contato_em_estado_que_saiu_ou_pode_ter_saido() {
		Instant comeco = emSp(15, 0, 0);
		var tipos = List.of("resposta_da_agenda", "aviso_da_equipe", "aviso_do_limite", "efeitos_aplicados");
		for (String tipo : tipos) {
			long c = compromisso("X" + tipo, null, null, sexta(9, 0).plus(Duration.ofMinutes(tipos.indexOf(tipo))), "marcado");
			assertThat(enviosDaAgenda.reservar(eventoDe(c), numA, tipo)).isPresent();
		}
		assertThat(enviosDaAgenda.mensagensAoContatoDesde(numA, comeco)).as("resposta, avisos à equipe e marca de efeitos não contam").isZero();
		for (String tipo : List.of("expirado", "aprovado")) {
			long c = compromisso("Y" + tipo, null, null, sexta(12, 0), "marcado");
			assertThat(enviosDaAgenda.reservar(eventoDe(c), numA, tipo)).isPresent();
		}
		long conf = compromisso("Conf", null, null, sexta(15, 0), "marcado");
		var reservaConf = enviosDaAgenda.reservarDoCompromisso(conf, numA, "confirmacao", lido(conf).inicio());
		long lem = compromisso("Lem", null, null, sexta(16, 0), "marcado");
		var reservaLem = enviosDaAgenda.reservarDoCompromisso(lem, numA, "lembrete", lido(lem).inicio());
		assertThat(enviosDaAgenda.mensagensAoContatoDesde(numA, comeco)).isEqualTo(4);
		assertThat(enviosDaAgenda.mensagensAoContatoDesde(numB, comeco)).as("outro número não conta").isZero();
		assertThat(enviosDaAgenda.mensagensAoContatoDesde(numA, relogio.instant().plusSeconds(60))).as("só desde o começo do dia").isZero();
		enviosDaAgenda.concluirDoCompromisso(reservaConf.orElseThrow(), "falhou", null, null);
		enviosDaAgenda.concluirDoCompromisso(reservaLem.orElseThrow(), "pulada", null, "janela");
		assertThat(enviosDaAgenda.mensagensAoContatoDesde(numA, comeco)).as("falhou e pulada não gastam o teto").isEqualTo(2);
	}
}
