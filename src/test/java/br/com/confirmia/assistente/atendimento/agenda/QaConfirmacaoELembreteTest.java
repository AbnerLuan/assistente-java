package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.ModeloDeTexto;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;

/**
 * QA da AG5 (confirmação, lembrete e faltas do laço): tenta quebrar o laço com vários laços em paralelo, reinício, remarcação entre a leitura e o envio, bordas da janela e do fuso, teto por
 * número, falhas da Evolution (pausa), contato inelegível, modelo de texto, avisos do dia e a agenda desligada no meio do dia. Evolution e Anthropic são as falsas do loopback; nenhum
 * WhatsApp real. As rotas HTTP (configuração 422, faltas) ficam em {@code agenda.api.QaFaltasEConfiguracaoDaAg5Test}.
 */
class QaConfirmacaoELembreteTest extends BaseDaConfirmacao {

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

	// --- apoio ---

	private LacoDaConfirmacao novoLaco() {
		return new LacoDaConfirmacao(percurso, portao, consultas, enviosDaAgenda, freios, envioDoCompromisso, avisos, conversas, numeros, relogio, tarefas);
	}

	/** {@code n} laços novos, cada um numa thread, largando juntos; devolve a soma dos envios. */
	private int emParalelo(int n) throws Exception {
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(n);
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<Integer>>();
			for (int i = 0; i < n; i++) {
				var laco = novoLaco();
				Callable<Integer> tarefa = () -> {
					largada.await();
					return laco.voltarEmCadaCliente();
				};
				futuros.add(pool.submit(tarefa));
			}
			largada.countDown();
			int total = 0;
			for (var f : futuros) {
				total += f.get(90, TimeUnit.SECONDS);
			}
			return total;
		}
		finally {
			pool.shutdownNow();
		}
	}

	private static String jidDe(int i) {
		return "5542999991" + String.format("%03d", i) + SUFIXO;
	}

	private static String ts(Instant i) {
		return i.toString();
	}

	private void fusoDaAgenda(String zona) {
		semearAg("UPDATE agenda SET fuso = '" + zona + "' WHERE id = 1");
	}

	private void relogioEm(ZoneId zona, int ano, int mes, int dia, int hora, int minuto, int segundo) {
		relogio.definir(LocalDateTime.of(ano, mes, dia, hora, minuto, segundo).atZone(zona).toInstant());
	}

	private static Instant em(ZoneId zona, int ano, int mes, int dia, int hora, int minuto) {
		return LocalDateTime.of(ano, mes, dia, hora, minuto).atZone(zona).toInstant();
	}

	/** {@code n} envios já reservados do número (compromissos de mentira, já passados), com a reserva em {@code quando}. */
	private void semearEnvios(long numeroId, String tipo, String estado, Instant quando, int n) {
		for (int i = 0; i < n; i++) {
			long dummy = compromisso("Antigo " + i, null, null, emSp(1, 8, 0).plus(Duration.ofMinutes(i)), "atendido");
			semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numeroId + ", " + dummy
					+ ", '"
					+ tipo + "', '" + ts(emSp(1, 8, 0).plus(Duration.ofMinutes(i))) + "', '" + ts(quando) + "', '" + estado + "')");
		}
	}

	private long contarEnviadas() {
		return jdbc.sql("SELECT count(*) FROM agenda_envio WHERE tipo = 'confirmacao' AND estado = 'enviada'").query(Long.class).single();
	}

	private long reservadasDoNumeroHoje(long numeroId) {
		return jdbc.sql(
				"SELECT count(*) FROM agenda_envio WHERE numero_id = ? AND estado IN ('reservada', 'enviada', 'incerta') AND tipo IN ('confirmacao', 'lembrete') "
						+ "AND reservada_em >= ?")
				.params(numeroId, java.time.OffsetDateTime.ofInstant(emSp(15, 0, 0), java.time.ZoneOffset.UTC)).query(Long.class).single();
	}

	// --- CAG5.1: quatro laços em paralelo e reinício no meio ---

	@Test
	void qa_cag5_1_quatro_lacos_em_paralelo_com_reinicio_no_meio_cada_compromisso_recebe_uma_confirmacao() throws Exception {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 8; i++) {
			long conversa = conversaDe(jidDe(i), "Pessoa" + i);
			ids.add(compromisso("Pessoa " + i, null, conversa, sexta(9 + i, 0), "marcado"));
		}
		// o processo caiu entre a reserva e o POST de dois deles
		for (int i : new int[]{6, 7}) {
			semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + ids.get(i)
					+ ", 'confirmacao', '" + ts(sexta(9 + i, 0)) + "', '" + ts(relogio.instant().minus(Duration.ofMinutes(1))) + "', 'reservada')");
		}
		for (int rodada = 0; rodada < 14; rodada++) {
			emParalelo(4);
			relogio.avancar(Duration.ofSeconds(200));
			if (rodada == 1) {
				// o reinício no meio da tarde: nenhuma volta está em andamento, a subida marca o que ficou reservado
				assertThat(novoLaco().recuperarNaSubida()).isGreaterThanOrEqualTo(2);
			}
		}
		for (int i = 0; i < 6; i++) {
			assertThat(enviadasAo(jidDe(i))).as("compromisso %d recebe exatamente uma confirmação", i).hasSize(1);
			assertThat(linhasDeEnvio(ids.get(i), "confirmacao")).hasSize(1);
			assertThat(estadoDoEnvio(ids.get(i), "confirmacao")).isEqualTo("enviada");
			assertThat(eventosDoSistema(ids.get(i), "confirmacao_pedida")).isEqualTo(1);
		}
		for (int i : new int[]{6, 7}) {
			assertThat(enviadasAo(jidDe(i))).as("reserva incerta não reenvia (%d)", i).isEmpty();
			assertThat(estadoDoEnvio(ids.get(i), "confirmacao")).isEqualTo("incerta");
			assertThat(linhasDeEnvio(ids.get(i), "confirmacao")).hasSize(1);
		}
	}

	// --- DG5.1/DG5.3: um envio por volta por número, mesmo com dois laços; dois laços não passam do teto ---

	@Test
	void qa_cag5_1_dois_lacos_juntos_mandam_no_maximo_um_envio_por_volta_no_mesmo_numero() throws Exception {
		for (int i = 0; i < 4; i++) {
			compromisso("Pessoa " + i, null, conversaDe(jidDe(i), "P" + i), sexta(9 + i, 0), "marcado");
		}
		int enviadas = emParalelo(2);
		assertThat(envios()).as("DG5.1/DG5.3: no máximo um envio por volta por número; o espaçamento de 45 a 180 s vale entre os laços também").hasSize(1);
		assertThat(enviadas).isEqualTo(1);
	}

	@Test
	void qa_cag5_3_dois_lacos_juntos_nao_passam_do_teto_de_40() throws Exception {
		semearEnvios(numA, "confirmacao", "enviada", emSp(15, 9, 0), 39);
		for (int i = 0; i < 4; i++) {
			compromisso("Pessoa " + i, null, conversaDe(jidDe(i), "P" + i), sexta(9 + i, 0), "marcado");
		}
		emParalelo(2);
		assertThat(reservadasDoNumeroHoje(numA)).as("teto de 40 por número e dia: 39 já enviadas, só cabe mais uma").isLessThanOrEqualTo(40);
		assertThat(envios()).hasSize(1);
	}

	@Test
	void qa_cag5_3_teto_exatamente_atingido_a_quadragesima_sai_e_a_quadragesima_primeira_fica_pulada() {
		semearEnvios(numA, "confirmacao", "enviada", emSp(15, 9, 0), 39);
		long c1 = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(11, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(passarEVoltar(300)).as("40 reservadas hoje: o teto segura").isZero();
		assertThat(enviadasAo(CLI2)).isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(c2, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c2, "confirmacao")).isEqualTo("teto");
		assertThat(enviadasAo(CLI2)).isEmpty();
	}

	@Test
	void qa_cag5_3_dois_numeros_do_mesmo_cliente_nao_compartilham_o_teto() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		semearEnvios(numA, "confirmacao", "enviada", emSp(15, 9, 0), 40);
		long deA = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long conversaB = semearConversa(numB, CLI2, "Beto", "ia");
		long deB = compromisso("Beto", null, conversaB, sexta(11, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).as("o número A está no teto; o B não").isEqualTo(1);
		assertThat(enviadasAo(CLI2)).as("o número B enviou o seu").hasSize(1);
		assertThat(enviadasAo(CLI)).as("o número A não passa do teto").isEmpty();
		assertThat(estadoDoEnvio(deB, "confirmacao")).isEqualTo("enviada");
		assertThat(jdbc.sql("SELECT numero_id FROM agenda_envio WHERE compromisso_id = ? AND tipo = 'confirmacao'").param(deB).query(Long.class).single())
				.isEqualTo(numB);
		assertThat(linhasDeEnvio(deA, "confirmacao")).isEmpty();
	}

	@Test
	void qa_cag5_3_o_dia_do_teto_e_o_do_fuso_da_agenda_e_nao_o_utc() {
		var mao = ZoneId.of("America/Manaus");
		fusoDaAgenda("America/Manaus");
		relogioEm(mao, 2026, 10, 15, 17, 0, 0);
		// 40 reservas às 23:30 de ontem em Manaus (03:30 UTC de hoje): são de ontem, não contam
		semearEnvios(numA, "confirmacao", "enviada", em(mao, 2026, 10, 14, 23, 30), 40);
		compromisso("Ana", null, conversaDe(CLI, "Ana"), em(mao, 2026, 10, 16, 10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).as("reservas de ontem no fuso da agenda não contam para o teto de hoje").isEqualTo(1);
	}

	@Test
	void qa_cag5_3_resposta_da_agenda_nao_e_mensagem_ativa_e_nao_conta_para_o_teto() {
		semearEnvios(numA, "resposta_da_agenda", "enviada", emSp(15, 9, 0), 40);
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente())
				.as("DG5.3: o teto conta confirmacao, lembrete, oferta_da_espera, aprovado e expirado; a resposta a quem pediu não").isEqualTo(1);
	}

	// --- CAG5.5: remarcado ou cancelado entre a reserva e o envio ---

	@Test
	void qa_cag5_5_remarcado_entre_a_leitura_e_o_envio_so_o_horario_novo_e_confirmado() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversa, sexta(11, 0), "marcado");
		var agenda = consultas.agenda();
		var candidatos = consultas.paraConfirmar(agenda.idGravado(), java.time.LocalDate.of(2026, 10, 16));
		assertThat(candidatos).hasSize(1);
		var ctx = new EnvioDoCompromisso.Contexto(agenda, SP, consultas.numerosDaAgenda(agenda.idGravado()));
		semearAg("UPDATE agenda_compromisso SET inicio = '" + ts(sexta(14, 0)) + "', fim = '" + ts(sexta(15, 0)) + "' WHERE id = " + c);
		assertThat(envioDoCompromisso.tentar(candidatos.getFirst(), "confirmacao", numA, ctx)).isFalse();
		assertThat(envios()).as("nenhuma mensagem do horário antigo").isEmpty();
		assertThat(passarEVoltar(200)).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(enviadasAo(CLI).getFirst()).contains("às 14:00").doesNotContain("11:00");
		assertThat(linhasDeEnvio(c, "confirmacao")).as("uma linha por início: o velho pulado, o novo enviado").hasSize(2);
	}

	@Test
	void qa_cag5_5_cancelado_ou_confirmado_antes_da_volta_nunca_recebe_a_confirmacao() {
		long a = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(9, 0), "marcado");
		long b = compromisso("Bia", null, conversaDe(CLI2, "Bia"), sexta(10, 0), "marcado");
		long c = compromisso("Cris", null, conversaDe(CLI3, "Cris"), sexta(11, 0), "marcado");
		semearAg("UPDATE agenda_compromisso SET situacao = 'cancelado' WHERE id = " + a);
		semearAg("UPDATE agenda_compromisso SET situacao = 'confirmado' WHERE id = " + b);
		semearAg(
				"UPDATE agenda_compromisso SET situacao = 'pendente', pendente_ate = '" + ts(relogio.instant().plus(Duration.ofDays(1))) + "' WHERE id = " + c);
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(envios()).isEmpty();
		assertThat(contarDaAgenda("agenda_envio")).isZero();
	}

	@Test
	void qa_cag5_5_a_regra_das_24_horas_na_borda_do_criado_e_do_remarcado() {
		// exatamente 24 h entre a criação e o início: sai; 1 s a menos: não sai
		long exato = compromissoCriadoEm("Ana", null, conversaDe(CLI, "Ana"), sexta(17, 0), "marcado", sexta(17, 0).minus(Duration.ofHours(24)));
		long quase = compromissoCriadoEm("Bia", null, conversaDe(CLI2, "Bia"), sexta(18, 0), "marcado",
				sexta(18, 0).minus(Duration.ofHours(24)).plusSeconds(1));
		// remarcado há 1 h para amanhã: a "criação" é a remarcação
		long remarcado = compromisso("Cris", null, conversaDe(CLI3, "Cris"), sexta(9, 0), "marcado");
		semearAg("INSERT INTO agenda_evento (compromisso_id, tipo, origem, de_inicio, para_inicio, em) VALUES (" + remarcado + ", 'remarcado', 'painel', '"
				+ ts(sexta(8, 0)) + "', '" + ts(sexta(9, 0)) + "', '" + ts(relogio.instant().minus(Duration.ofHours(1))) + "')");
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(estadoDoEnvio(exato, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(quase, "confirmacao")).as("a 23:59:59 do início").isNull();
		assertThat(estadoDoEnvio(remarcado, "confirmacao")).as("remarcado há menos de 24 h do início").isNull();
	}

	// --- bordas da janela e do fuso ---

	@Test
	void qa_janela_19_59_59_envia_e_20_00_deixa_pulada() {
		long c1 = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(11, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 19, 59, 59));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("enviada");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(estadoDoEnvio(c2, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c2, "confirmacao")).as("sem o teto atingido, o que não coube até as 20:00 fica pulado com o motivo janela")
				.isEqualTo("janela");
		assertThat(enviadasAo(CLI2)).isEmpty();
	}

	@Test
	void qa_janela_07_59_59_nada_sai_e_as_08_00_o_que_esperava_sai() {
		semearAg("UPDATE agenda SET confirmacao_hora = '06:00' WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 7, 59, 59));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 15, 8, 0, 0));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
	}

	@Test
	void qa_lembrete_07_59_59_nao_sai_e_as_08_00_sai() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "confirmado");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 7, 59, 59));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 0, 0));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
	}

	@Test
	void qa_fuso_manaus_a_hora_da_confirmacao_a_janela_e_o_amanha_sao_os_da_agenda() {
		var mao = ZoneId.of("America/Manaus");
		fusoDaAgenda("America/Manaus");
		long hojeNoite = compromisso("Hoje", null, conversaDe(CLI3, "Hoje"), em(mao, 2026, 10, 15, 23, 30), "marcado");
		long sexta10 = compromisso("Ana", null, conversaDe(CLI, "Ana"), em(mao, 2026, 10, 16, 10, 0), "marcado");
		long sexta2330 = compromisso("Bia", null, conversaDe(CLI2, "Bia"), em(mao, 2026, 10, 16, 23, 30), "marcado");
		// 17:00 de São Paulo é 16:00 em Manaus: antes da hora da confirmação
		assertThat(laco.voltarEmCadaCliente()).as("17:00 em São Paulo = 16:00 em Manaus").isZero();
		relogioEm(mao, 2026, 10, 15, 16, 59, 59);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		relogioEm(mao, 2026, 10, 15, 17, 0, 0);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI).getFirst()).contains("amanhã, sexta, 16/10").contains("às 10:00");
		assertThat(passarEVoltar(200)).isEqualTo(1);
		assertThat(enviadasAo(CLI2).getFirst()).as("23:30 de sexta em Manaus já é sábado em São Paulo").contains("amanhã, sexta, 16/10").contains("às 23:30");
		for (int i = 0; i < 3; i++) {
			passarEVoltar(200);
		}
		assertThat(enviadasAo(CLI3)).as("o das 23:30 de hoje em Manaus não é de amanhã").isEmpty();
		assertThat(linhasDeEnvio(hojeNoite, "confirmacao")).isEmpty();
		assertThat(estadoDoEnvio(sexta10, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(sexta2330, "confirmacao")).isEqualTo("enviada");
	}

	@Test
	void qa_fuso_manaus_a_janela_fecha_as_20_00_de_manaus() {
		var mao = ZoneId.of("America/Manaus");
		fusoDaAgenda("America/Manaus");
		long c1 = compromisso("Ana", null, conversaDe(CLI, "Ana"), em(mao, 2026, 10, 16, 10, 0), "marcado");
		long c2 = compromisso("Bia", null, conversaDe(CLI2, "Bia"), em(mao, 2026, 10, 16, 11, 0), "marcado");
		relogioEm(mao, 2026, 10, 15, 19, 59, 59);
		assertThat(laco.voltarEmCadaCliente()).as("19:59:59 em Manaus (20:59:59 em São Paulo) ainda está na janela").isEqualTo(1);
		relogioEm(mao, 2026, 10, 15, 20, 0, 0);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("enviada");
		assertThat(motivoDoEnvio(c2, "confirmacao")).as("sem o teto atingido, o que não coube até as 20:00 fica pulado com o motivo janela")
				.isEqualTo("janela");
	}

	@Test
	void qa_fuso_virada_do_horario_de_verao_em_nova_york_o_dia_de_25_horas() {
		var ny = ZoneId.of("America/New_York");
		fusoDaAgenda("America/New_York");
		// fim do horário de verão: domingo 01/11/2026 tem 25 horas; a confirmação é de sábado 17:00
		relogioEm(ny, 2026, 10, 31, 17, 0, 0);
		long a = compromisso("Ana", null, conversaDe(CLI, "Ana"), em(ny, 2026, 11, 1, 0, 30), "marcado");
		long b = compromisso("Bia", null, conversaDe(CLI2, "Bia"), em(ny, 2026, 11, 1, 23, 30), "marcado");
		long c = compromisso("Cris", null, conversaDe(CLI3, "Cris"), em(ny, 2026, 11, 2, 0, 30), "marcado");
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(estadoDoEnvio(a, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(b, "confirmacao")).as("23:30 do dia de 25 horas").isEqualTo("enviada");
		assertThat(linhasDeEnvio(c, "confirmacao")).as("00:30 de segunda não é de amanhã").isEmpty();
		assertThat(enviadasAo(CLI).getFirst()).contains("amanhã, domingo, 01/11").contains("às 00:30");
		assertThat(enviadasAo(CLI2).getFirst()).contains("às 23:30");
	}

	@Test
	void qa_fuso_virada_para_o_horario_de_verao_em_nova_york_o_dia_de_23_horas_e_o_lembrete() {
		var ny = ZoneId.of("America/New_York");
		fusoDaAgenda("America/New_York");
		relogioEm(ny, 2026, 3, 7, 17, 0, 0);
		long a = compromisso("Ana", null, conversaDe(CLI, "Ana"), em(ny, 2026, 3, 8, 0, 30), "marcado");
		long b = compromisso("Bia", null, conversaDe(CLI2, "Bia"), em(ny, 2026, 3, 8, 23, 30), "marcado");
		long c = compromisso("Cris", null, conversaDe(CLI3, "Cris"), em(ny, 2026, 3, 9, 0, 30), "marcado");
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(estadoDoEnvio(a, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDoEnvio(b, "confirmacao")).isEqualTo("enviada");
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
		// o lembrete no dia da virada: 180 min antes das 14:00 (EDT) são 11:00 locais
		semearAg("UPDATE agenda SET lembrete_min_antes = 180, confirmacao_ativa = false WHERE id = 1");
		long d = compromisso("Duda", null, conversaDe(jidDe(1), "Duda"), em(ny, 2026, 3, 8, 14, 0), "confirmado");
		relogioEm(ny, 2026, 3, 8, 10, 59, 59);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		relogioEm(ny, 2026, 3, 8, 11, 0, 0);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(d, "lembrete")).isEqualTo("enviada");
		assertThat(enviadasAo(jidDe(1)).getFirst()).contains("às 14:00");
	}

	// --- Evolution fora do ar: pausa de 1 h ---

	@Test
	void qa_evolution_falhando_tres_vezes_pausa_uma_hora_e_nao_reenvia_o_que_ja_foi() {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 6; i++) {
			ids.add(compromisso("Pessoa " + i, null, conversaDe(jidDe(i), "P" + i), sexta(9 + i, 0), "marcado"));
		}
		// a primeira sai; depois a Evolution cai
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(jidDe(0))).hasSize(1);
		evo.falhar("sendtext", "500");
		for (int i = 0; i < 3; i++) {
			assertThat(passarEVoltar(200)).as("tentativa %d", i + 1).isEqualTo(1);
		}
		assertThat(contarEnviadas()).as("só a primeira saiu; as três seguintes a Evolution recusou").isEqualTo(1);
		int pedidosAteAqui = evo.chamadas("sendtext").size();
		// pausado: a Evolution voltou, mas o número fica quieto por uma hora
		evo.curar("sendtext");
		assertThat(passarEVoltar(200)).isZero();
		assertThat(passarEVoltar(1800)).isZero();
		assertThat(passarEVoltar(1500)).as("57 minutos depois da terceira falha").isZero();
		assertThat(evo.chamadas("sendtext")).as("nenhum pedido durante a pausa").hasSize(pedidosAteAqui);
		assertThat(passarEVoltar(400)).as("depois da pausa volta a enviar").isEqualTo(1);
		assertThat(enviadasAo(jidDe(4))).hasSize(1);
		// o que já foi, não repete; o que falhou, também não é reenviado
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(enviadasAo(jidDe(0))).hasSize(1);
		for (int i = 0; i < 6; i++) {
			assertThat(enviadasAo(jidDe(i)).size()).as("pessoa %d", i).isLessThanOrEqualTo(1);
			assertThat(linhasDeEnvio(ids.get(i), "confirmacao")).hasSize(1);
		}
	}

	@Test
	void qa_evolution_fora_ao_verificar_o_whatsapp_nao_reserva_nada_e_conta_para_a_pausa() {
		evo.falhar("numeros", "500");
		for (int i = 0; i < 4; i++) {
			compromisso("Pessoa " + i, "5531988880" + String.format("%03d", i), null, sexta(9 + i, 0), "marcado");
		}
		int conversasAntes = totalDeConversas();
		for (int i = 0; i < 5; i++) {
			passarEVoltar(200);
		}
		assertThat(envios()).isEmpty();
		assertThat(contarDaAgenda("agenda_envio")).as("nada reservado enquanto não se sabe se a pessoa tem WhatsApp").isZero();
		assertThat(totalDeConversas()).isEqualTo(conversasAntes);
		evo.curar("numeros");
		assertThat(passarEVoltar(3700)).isEqualTo(1);
		assertThat(envios()).hasSize(1);
	}

	@Test
	void qa_resposta_invalida_da_verificacao_do_whatsapp_nao_derruba_o_laco() {
		evo.corpoDosNumeros("{\"nao\":\"e lista\"}");
		compromisso("Eva", "5531988880001", null, sexta(10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).isGreaterThanOrEqualTo(0);
		assertThat(envios()).isEmpty();
		evo.corpoDosNumeros(null);
		passarEVoltar(200);
		passarEVoltar(200);
	}

	// --- contato inelegível ---

	@Test
	void qa_grupo_lid_silenciada_e_variantes_do_nono_digito_nunca_recebem() {
		long grupo = semearConversa(numA, "120363000000000099@g.us", "Grupo", "ia");
		semearAg("UPDATE conversa SET tipo_jid = 'grupo' WHERE id = " + grupo);
		long lid = semearConversa(numA, "123456789012345@lid", "Lid", "ia");
		long silenciada = semearConversa(numA, CLI3, "Sil", "silenciada");
		compromisso("Grupo", null, grupo, sexta(9, 0), "marcado");
		compromisso("Lid", null, lid, sexta(10, 0), "marcado");
		compromisso("Sil", null, silenciada, sexta(11, 0), "marcado");
		// "Não é cliente" guardado sem o nono dígito; o compromisso traz o telefone com ele
		long ignorada = compromisso("Ivo", "5542999990002", null, sexta(12, 0), "marcado");
		semearAg("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) VALUES (" + numA + ", '554299990002', now(), 'teste')");
		// bloqueado com o jid sem o nono dígito
		long bloqueada = compromisso("Bia", "5542999990004", null, sexta(13, 0), "marcado");
		semearAg("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (" + numA + ", '554299990004@s.whatsapp.net', 'teste', now())");
		for (int i = 0; i < 8; i++) {
			passarEVoltar(200);
		}
		assertThat(envios()).as("nenhum envio a grupo, @lid, silenciada, não é cliente ou bloqueado (mesmo com o nono dígito diferente)").isEmpty();
		assertThat(estadoDoEnvio(ignorada, "confirmacao")).isEqualTo("pulada");
		assertThat(estadoDoEnvio(bloqueada, "confirmacao")).isEqualTo("pulada");
	}

	@Test
	void qa_conversa_com_a_equipe_humano_recebe_a_confirmacao_e_o_estado_nao_muda() {
		long conversa = conversaDe(CLI, "Ana");
		semearAg("UPDATE atendimento_conversa SET estado = 'humano' WHERE conversa_id = " + conversa);
		long c = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).as("DG5.9/risco 2: com a equipe a confirmação sai, a IA é que não responde").isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
	}

	@Test
	void qa_conversa_apagada_pelo_titular_anonimiza_o_compromisso_e_nada_sai() {
		long conversa = conversaDe(CLI, "Ana");
		long comConversa = compromisso("Ana", "5542999990001", conversa, sexta(10, 0), "marcado");
		long soTelefone = compromisso("Ana", "5542999990001", null, sexta(11, 0), "marcado");
		retencao.apagarTitular(numA, CLI);
		assertThat(jdbc.sql("SELECT contato_nome FROM agenda_compromisso WHERE id = ?").param(comConversa).query(String.class).single()).isEqualTo("(apagado)");
		assertThat(jdbc.sql("SELECT contato_nome FROM agenda_compromisso WHERE id = ?").param(soTelefone).query(String.class).single()).isEqualTo("(apagado)");
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(envios()).as("titular apagado nunca recebe").isEmpty();
		assertThat(totalDeConversas()).as("nenhuma conversa recriada").isZero();
		assertThat(motivoDoEnvio(comConversa, "confirmacao")).isEqualTo("sem_telefone");
		assertThat(motivoDoEnvio(soTelefone, "confirmacao")).isEqualTo("sem_telefone");
	}

	@Test
	void qa_conversa_de_outro_numero_sai_pelo_numero_da_conversa_e_nunca_por_outro() {
		long conversaB = semearConversa(numB, CLI2, "Beto", "ia");
		long c = compromisso("Beto", null, conversaB, sexta(10, 0), "marcado");
		laco.voltarEmCadaCliente();
		passarEVoltar(200);
		for (var e : envios()) {
			assertThat(e.instancia()).as("nunca pelo número A para a conversa do B").isNotEqualTo("atend-a");
		}
		assertThat(linhasDeEnvio(c, "confirmacao").size()).isLessThanOrEqualTo(1);
	}

	// --- modelo de texto ---

	@Test
	void qa_modelo_de_texto_malformado_nunca_lanca_excecao_e_o_erro_vem_em_portugues() {
		var ruins = List.of("", "   ", "\n\t", "{}", "{ dia} {hora}", "{DIA} {hora}", "{dia} {hora} {", "{dia} {hora} }", "}{dia}{hora}", "{dia}{hora}{{nome}}",
				"{dia}{hora}{nome", "{dia}{hora}{nome}}", "{dia}{hora}{telefone}", "só texto", "{dia}", "{hora}", "{dia}{dia}", "{{dia}}{hora}",
				"{dia}{hora}" + "x".repeat(1_000_000));
		for (String ruim : ruins) {
			var r = ModeloDeTexto.conferir(ruim);
			assertThat(r.erro()).as("modelo ruim: [%s]", ruim.length() > 40 ? ruim.substring(0, 40) + "..." : ruim).isNotNull();
		}
		// com surrogate solto e NUL a conferência não pode lançar (a rota os recusa em 422; ver QaFaltasEConfiguracaoDaAg5Test)
		ModeloDeTexto.conferir((char) 0xD800 + "{dia}{hora}");
		ModeloDeTexto.conferir("{dia}{hora}" + (char) 0);
	}

	@Test
	void qa_modelo_de_texto_so_variaveis_unicode_e_emoji_nos_limites() {
		assertThat(ModeloDeTexto.conferir("{dia}{hora}").erro()).isNull();
		// 289 emojis de 4 bytes (2 chars UTF-16 cada) + as 11 das chaves = 300 pontos de código
		assertThat(ModeloDeTexto.conferir("{dia}{hora}" + "😀".repeat(289)).erro()).as("300 pontos de código cabem").isNull();
		assertThat(ModeloDeTexto.conferir("{dia}{hora}" + "😀".repeat(290)).erro()).as("301 pontos de código não cabem").isNotNull();
		assertThat(ModeloDeTexto.conferir("  ​{dia}{hora}​  ").erro()).as("espaço de largura zero é só texto").isNull();
		assertThat(ModeloDeTexto.conferir("مرحبا {nome}! {dia} {hora} 你好").erro()).isNull();
		assertThat(ModeloDeTexto.conferir("{dia}{hora}{profissional}{negocio}{servico}{nome}").erro()).isNull();
	}

	@Test
	void qa_modelo_editado_vai_para_o_envio_igual_a_montagem_e_o_valor_do_contato_nao_e_reexpandido() {
		String modelo = "🌸 {nome}, seu {servico} é {dia} às {hora}! Responda *sim* ✅";
		semearAg("UPDATE agenda SET texto_confirmacao = '" + modelo + "' WHERE id = 1");
		compromisso("Ana Maria Souza", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		compromisso("{hora}Joe $1 \\", null, conversaDe(CLI2, "Joe"), sexta(11, 0), "marcado");
		laco.voltarEmCadaCliente();
		passarEVoltar(200);
		var valores = Map.of("nome", "Ana", "servico", "Corte", "dia", "amanhã, sexta, 16/10", "hora", "10:00", "profissional", "", "negocio", "");
		assertThat(enviadasAo(CLI)).containsExactly("🌸 Ana, seu Corte é amanhã, sexta, 16/10 às 10:00! Responda *sim* ✅");
		assertThat(enviadasAo(CLI).getFirst()).isEqualTo(ModeloDeTexto.montar(modelo, valores));
		assertThat(enviadasAo(CLI2)).containsExactly("🌸 {hora}Joe, seu Corte é amanhã, sexta, 16/10 às 11:00! Responda *sim* ✅");
	}

	@Test
	void qa_modelo_de_lembrete_editado_sai_com_hoje_e_a_hora() {
		semearAg(
				"UPDATE agenda SET texto_lembrete = 'Hoje tem {servico}: {dia} às {hora} 😉', lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(14, 0), "marcado");
		sextaAs(12, 0);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("Hoje tem Corte: hoje às 14:00 😉");
	}

	@Test
	void qa_nome_em_branco_nao_gera_oi_virgula_exclamacao() {
		compromisso(" ", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI).getFirst()).as("sem nome, a saudação não deixa 'Oi, !'").doesNotContain("Oi, !");
	}

	// --- avisos do dia ---

	@Test
	void qa_aviso_sem_confirmacao_com_dois_lacos_sai_uma_vez_trinta_linhas_e_sem_observacao() throws Exception {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		Instant ontem = relogio.instant().minus(Duration.ofHours(20));
		for (int i = 0; i < 35; i++) {
			Instant inicio = sexta(9, 0).plus(Duration.ofMinutes(15L * i));
			long c = compromisso("Pessoa " + String.format("%02d", i), null, null, inicio, "marcado");
			semearAg("UPDATE agenda_compromisso SET observacao = 'OBS-SECRETA-" + i + "' WHERE id = " + c);
			semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + c
					+ ", 'confirmacao', '"
					+ ts(inicio) + "', '" + ts(ontem) + "', 'enviada')");
		}
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 29, 59));
		emParalelo(2);
		assertThat(enviadasAo(GRUPO_INTERNO)).as("antes das 08:30").isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30, 0));
		emParalelo(2);
		var grupo = enviadasAo(GRUPO_INTERNO);
		assertThat(grupo).as("uma vez por dia por número, mesmo com dois laços").hasSize(1);
		assertThat(grupo.getFirst().lines().count()).isEqualTo(32);
		assertThat(grupo.getFirst()).endsWith("e mais 5, veja no painel").doesNotContain("OBS-SECRETA");
		assertThat(contarDaAgenda("agenda_aviso_do_dia")).isEqualTo(1);
	}

	@Test
	void qa_agenda_desligada_as_08_30_nao_manda_o_aviso() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + c
				+ ", 'confirmacao', '"
				+ ts(sexta(10, 0)) + "', '" + ts(relogio.instant()) + "', 'enviada')");
		semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30, 0));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).isEmpty();
		assertThat(contarDaAgenda("agenda_aviso_do_dia")).isZero();
	}

	// --- agenda desligada em qualquer nível no meio do dia ---

	@Test
	void qa_agenda_desligada_em_qualquer_nivel_no_meio_do_dia_nada_mais_sai_e_nada_se_reenvia() {
		for (int i = 0; i < 8; i++) {
			compromisso("Pessoa " + i, null, conversaDe(jidDe(i), "P" + i), sexta(9 + i, 0), "marcado");
		}
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		long linhas = contarDaAgenda("agenda_envio");
		int mensagens = envios().size();

		semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
		assertThat(passarEVoltar(200)).as("agenda inativa").isZero();
		semearAg("UPDATE agenda SET ativa = true WHERE id = 1");

		ligarAFuncao(false);
		assertThat(passarEVoltar(200)).as("função desligada para o cliente").isZero();
		ligarAFuncao(true);

		semearAg("UPDATE agenda SET confirmacao_ativa = false WHERE id = 1");
		assertThat(passarEVoltar(200)).as("confirmação desligada").isZero();
		semearAg("UPDATE agenda SET confirmacao_ativa = true WHERE id = 1");

		semearAg("UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		assertThat(passarEVoltar(200)).as("número desconectado").isZero();
		semearAg("UPDATE numero SET status = 'conectado' WHERE id = " + numA);

		semearAg("DELETE FROM agenda_numero WHERE numero_id = " + numA);
		assertThat(passarEVoltar(200)).as("número que deixou de apontar para a agenda").isZero();
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numA + ", 1)");

		assertThat(contarDaAgenda("agenda_envio")).as("nada foi reservado nem pulado enquanto estava desligado").isEqualTo(linhas);
		assertThat(envios()).hasSize(mensagens);
		// ligado de novo, volta a andar e não repete o primeiro
		assertThat(passarEVoltar(400)).isEqualTo(1);
		assertThat(enviadasAo(jidDe(0))).hasSize(1);
		assertThat(envios()).hasSize(mensagens + 1);
	}

	@Test
	void qa_agenda_desligada_entre_a_leitura_e_o_envio_nada_sai() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		var agenda = consultas.agenda();
		var candidatos = consultas.paraConfirmar(agenda.idGravado(), java.time.LocalDate.of(2026, 10, 16));
		var ctx = new EnvioDoCompromisso.Contexto(agenda, SP, consultas.numerosDaAgenda(agenda.idGravado()));
		semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
		assertThat(envioDoCompromisso.tentar(candidatos.getFirst(), "confirmacao", numA, ctx)).isFalse();
		assertThat(envios()).isEmpty();
		assertThat(estadoDoEnvio(c, "confirmacao")).isNotEqualTo("enviada");
		semearAg("UPDATE agenda SET ativa = true WHERE id = 1");
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(11, 0), "marcado");
		var c2Candidato = consultas.paraConfirmar(agenda.idGravado(), java.time.LocalDate.of(2026, 10, 16)).stream().filter(x -> x.id() == c2).findFirst()
				.orElseThrow();
		semearAg("UPDATE agenda SET confirmacao_ativa = false WHERE id = 1");
		assertThat(envioDoCompromisso.tentar(c2Candidato, "confirmacao", numA, ctx)).isFalse();
		assertThat(envios()).as("confirmação desligada entre a leitura e o envio").isEmpty();
	}
}
