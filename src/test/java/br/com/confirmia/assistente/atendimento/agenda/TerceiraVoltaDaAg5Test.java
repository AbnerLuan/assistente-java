package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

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
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;

/**
 * Terceira volta da AG5 (revisor final e code-review): R1 exceção não trava o número nem os seguintes; R2 telefone recusado (400/422) não é falha do número; R3 e C4 agenda desligada, desativada
 * ou número fora da agenda sob o lock não gravam pulada; R4 só o número dono envia; C1 telefone em E.164 BR; C2 número parado é temporário; C3 lembrete depois do fechamento sai na abertura; C5 aviso
 * do dia tenta de novo se falhou; C6 teto x janela. A Evolution é a falsa do loopback (nenhum WhatsApp real).
 */
class TerceiraVoltaDaAg5Test extends BaseDaConfirmacao {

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
	@Autowired
	EstadoDaConversa estado;

	// --- apoio ---

	private LacoDaConfirmacao lacoCom(ConsultasDaAgenda c, EnvioDoCompromisso envio) {
		return new LacoDaConfirmacao(percurso, portao, c, enviosDaAgenda, freios, envio, avisos, conversas, numeros, relogio, tarefas);
	}

	private EnvioDoCompromisso envioCom(EnvioNaConversa envioDaConversa) {
		return new EnvioDoCompromisso(consultas, enviosDaAgenda, operacoesDaAgenda, envioDaConversa, estado, conversas, elegibilidade, freios, portao, dados,
				(Clock) relogio);
	}

	private Compromisso lido(long id) {
		return consultas.compromisso(id).compromisso();
	}

	private EnvioDoCompromisso.Contexto contexto() {
		var agenda = consultas.agenda();
		return new EnvioDoCompromisso.Contexto(agenda, SP, consultas.numerosDaAgenda(agenda.idGravado()));
	}

	private long linhasEmAgendaEnvio() {
		return contarDaAgenda("agenda_envio");
	}

	// --- R1: exceção não trava o número nem os seguintes ---

	@Test
	void r1_compromisso_que_lanca_antes_da_reserva_nao_bloqueia_os_seguintes_da_mesma_volta() {
		long ruim = conversaDe(CLI, "Ana");
		long boa = conversaDe(CLI2, "Beto");
		long c1 = compromisso("Ana", null, ruim, sexta(9, 0), "marcado");
		long c2 = compromisso("Beto", null, boa, sexta(10, 0), "marcado");
		var falso = spy(envioNaConversa);
		doAnswer(inv -> {
			if ((Long) inv.getArgument(0) == ruim) {
				throw new IllegalStateException("falha determinística");
			}
			return inv.callRealMethod();
		}).when(falso).enviarNaConversa(anyLong(), anyString(), any(), any(), any());
		var l = lacoCom(consultas, envioCom(falso));
		assertThat(l.voltarEmCadaCliente()).as("o seguinte sai na mesma volta").isEqualTo(1);
		assertThat(estadoDoEnvio(c2, "confirmacao")).isEqualTo("enviada");
		assertThat(linhasDeEnvio(c1, "confirmacao")).as("o que lançou antes da reserva não deixa linha").isEmpty();
	}

	@Test
	void r1_excecao_na_volta_devolve_a_vez_do_numero() {
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var consultasQueQuebram = spy(consultas);
		doThrow(new IllegalStateException("leitura quebrou")).when(consultasQueQuebram).paraConfirmar(anyLong(), any(LocalDate.class));
		var l = lacoCom(consultasQueQuebram, envioDoCompromisso);
		assertThat(l.voltarEmCadaCliente()).isZero();
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).proximoEnvioEm()).as("a vez reivindicada foi devolvida (finally)").isNull();
		assertThat(passarEVoltar(1)).as("a volta seguinte, com a leitura de volta, envia sem esperar espaçamento").isEqualTo(1);
	}

	// --- R2: telefone recusado pela Evolution ---

	@Test
	void r2_verificacao_com_400_ou_422_pula_o_compromisso_e_nao_conta_como_falha_do_numero() {
		long c1 = compromisso("Eva", "5531988880001", null, sexta(9, 0), "marcado");
		long c2 = compromisso("Eli", "5531988880002", null, sexta(10, 0), "marcado");
		evo.falhar("numeros", "400");
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c1, "confirmacao")).isEqualTo("telefone_invalido");
		assertThat(estadoDoEnvio(c2, "confirmacao")).as("o seguinte também é tentado na mesma volta").isEqualTo("pulada");
		evo.falhar("numeros", "422");
		long c3 = compromisso("Ivo", "5531988880003", null, sexta(11, 0), "marcado");
		laco.voltarEmCadaCliente();
		assertThat(motivoDoEnvio(c3, "confirmacao")).isEqualTo("telefone_invalido");
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).as("nunca pausa o número").isNull();
		assertThat(jdbc.sql("SELECT coalesce(max(falhas_seguidas), 0) FROM agenda_envio_numero WHERE numero_id = ?").param(numA).query(Long.class).single())
				.isZero();
		evo.curar("numeros");
		long c4 = compromisso("Ana", "5531988880004", null, sexta(12, 0), "marcado");
		assertThat(passarEVoltar(200)).as("o número segue enviando").isEqualTo(1);
		assertThat(estadoDoEnvio(c4, "confirmacao")).isEqualTo("enviada");
	}

	@Test
	void r2_verificacao_com_500_continua_sendo_evolution_fora_e_nao_grava_pulada() {
		long c1 = compromisso("Eva", "5531988880001", null, sexta(9, 0), "marcado");
		evo.falhar("numeros", "500");
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(linhasDeEnvio(c1, "confirmacao")).isEmpty();
		evo.curar("numeros");
	}

	// --- R3 e C4: agenda desligada, confirmação desativada ou número fora da agenda sob o lock ---

	@Test
	void r3_agenda_desativada_ou_confirmacao_desligada_sob_o_lock_nao_grava_pulada_e_ainda_sai_se_religar() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var ctx = contexto();
		var candidato = lido(c);
		semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
		assertThat(envioDoCompromisso.tentar(candidato, "confirmacao", numA, ctx)).isFalse();
		assertThat(linhasDeEnvio(c, "confirmacao")).as("CAG5.4: agenda desativada não marca pulada").isEmpty();
		semearAg("UPDATE agenda SET ativa = true, confirmacao_ativa = false WHERE id = 1");
		assertThat(envioDoCompromisso.tentar(candidato, "confirmacao", numA, ctx)).isFalse();
		assertThat(linhasDeEnvio(c, "confirmacao")).as("confirmação desligada também não marca pulada").isEmpty();
		semearAg("UPDATE agenda SET confirmacao_ativa = true WHERE id = 1");
		assertThat(passarEVoltar(1)).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}

	@Test
	void c4_numero_que_deixou_de_apontar_para_a_agenda_sob_o_lock_nao_envia_nem_grava_pulada() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var ctx = contexto();
		var candidato = lido(c);
		semearAg("DELETE FROM agenda_numero WHERE numero_id = " + numA);
		assertThat(envioDoCompromisso.tentar(candidato, "confirmacao", numA, ctx)).isFalse();
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// --- R4: só o número dono do compromisso envia ---

	@Test
	void r4_tentativa_pelo_numero_da_volta_que_nao_e_o_da_conversa_nao_faz_nada() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var ctx = contexto();
		assertThat(envioDoCompromisso.tentarComVez(lido(c), "confirmacao", numB, ctx)).isEqualTo(EnvioDoCompromisso.Vez.NENHUMA);
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(envioDoCompromisso.tentarComVez(lido(c), "confirmacao", numA, ctx)).isEqualTo(EnvioDoCompromisso.Vez.ENVIOU);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}

	// --- C1: telefone em E.164 brasileiro ---

	@Test
	void c1_telefone_sem_o_55_ganha_o_ddi_e_a_conversa_nasce_com_o_telefone_certo() {
		long c = compromisso("Eva", "31988880001", null, sexta(10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
		assertThat(enviadasAo("5531988880001" + SUFIXO)).hasSize(1);
		assertThat(jdbc.sql("SELECT count(*) FROM conversa WHERE jid = '5531988880001@s.whatsapp.net'").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void c1_formas_validas_e_invalidas_do_telefone() {
		assertThat(ConversaParaOEnvio.telefoneE164("3188880001")).isEqualTo("553188880001");
		assertThat(ConversaParaOEnvio.telefoneE164("31988880001")).isEqualTo("5531988880001");
		assertThat(ConversaParaOEnvio.telefoneE164("+55 31 98888-0001")).isEqualTo("5531988880001");
		assertThat(ConversaParaOEnvio.telefoneE164("553188880001")).isEqualTo("553188880001");
		for (String ruim : List.of("123", "1234567890123456", "441234567890", "4412345678901", "abc", "0")) {
			assertThat(ConversaParaOEnvio.telefoneE164(ruim)).as(ruim).isNull();
		}
	}

	@Test
	void c1_telefone_invalido_vira_pulada_sem_chamar_a_evolution() {
		evo.falhar("numeros", "500");
		long c = compromisso("Eva", "441234567890", null, sexta(10, 0), "marcado");
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(motivoDoEnvio(c, "confirmacao")).as("com a Evolution fora, só não é falha se ela nem foi chamada").isEqualTo("telefone_invalido");
		assertThat(enviosDaAgenda.ritmoDoNumero(numA).pausadoAte()).isNull();
		evo.curar("numeros");
	}

	// --- C2: número parado é temporário ---

	@Test
	void c2_numero_parado_nao_entrega_a_conversa_a_outro_e_nao_grava_nada_ate_religar() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		semearAg("UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		var lista = List.of(numA, numB);
		assertThat(conversas.resolver(lido(c), lista).alvo().numeroId()).isEqualTo(numA);
		assertThat(conversas.numeroDe(lido(c), lista)).isEqualTo(numA);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
		semearAg("UPDATE numero SET status = 'conectado' WHERE id = " + numA);
		assertThat(passarEVoltar(200)).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}

	// --- C3: lembrete devido depois do fechamento sai na abertura do dia seguinte ---

	@Test
	void c3_lembrete_devido_entre_o_fechamento_e_a_meia_noite_sai_as_08_00_do_dia_seguinte() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 840, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		// devido às 20:00 de quinta: a janela fechou
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 30));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(linhasDeEnvio(c, "lembrete")).as("nada pulado: espera a abertura").isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 0));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
		assertThat(enviadasAo(CLI).getFirst()).contains("hoje").contains("10:00");
	}

	@Test
	void c3_lembrete_devido_depois_do_fechamento_com_menos_de_30_min_na_abertura_fica_pulado() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 600, confirmacao_ativa = false WHERE id = 1");
		// início às 08:20: devido 22:20 da véspera; às 08:00 faltam só 20 min
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(8, 20), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 0));
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c, "lembrete")).isEqualTo("janela");
		assertThat(envios()).isEmpty();
	}

	// --- C5: aviso do dia que falhou tenta de novo ---

	private void confirmacoesEnviadasEGrupo() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		compromisso("Ana Souza", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		passarEVoltar(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	@Test
	void c5_aviso_sem_confirmacao_que_falhou_e_solto_e_sai_na_volta_seguinte() {
		confirmacoesEnviadasEGrupo();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30));
		evo.roteiroDoSendText("400");
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("uma tentativa, recusada pela Evolution").hasSize(1);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'sem_confirmacao'").query(Long.class).single())
				.as("falhou: o dia não ficou gasto").isZero();
		relogio.avancar(Duration.ofSeconds(200));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("a segunda tentativa saiu").hasSize(2);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'sem_confirmacao'").query(Long.class).single()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(200));
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("depois de enviado, uma vez por dia").hasSize(2);
	}

	@Test
	void c5_aviso_incerto_nao_e_reenviado() {
		confirmacoesEnviadasEGrupo();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30));
		evo.roteiroDoSendText("500");
		laco.voltarEmCadaCliente();
		for (int i = 0; i < 3; i++) {
			relogio.avancar(Duration.ofSeconds(200));
			laco.voltarEmCadaCliente();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'sem_confirmacao'").query(Long.class).single()).as("incerta fica reservado")
				.isEqualTo(1);
		assertThat(enviadasAo(GRUPO_INTERNO)).as("uma só tentativa: incerta nunca é reenviada").hasSize(1);
	}

	@Test
	void c5_excecao_ao_montar_o_aviso_nao_gasta_o_dia() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var quebra = spy(consultas);
		doThrow(new IllegalStateException("leitura quebrou")).when(quebra).compromisso(anyLong());
		var aviso = new AvisosDoDia(quebra, enviosDaAgenda, grupo);
		assertThatThrownBy(() -> aviso.teto(numA, List.of(lido(c)), SP, relogio.instant())).isInstanceOf(IllegalStateException.class);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'teto'").query(Long.class).single()).isZero();
		assertThat(avisos.teto(numA, List.of(lido(c)), SP, relogio.instant())).as("com a leitura de volta o aviso sai").isTrue();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
	}

	// --- C6: teto x janela ---

	@Test
	void c6_sem_teto_o_que_nao_coube_fica_janela_e_o_aviso_diz_que_a_janela_fechou() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c1 = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long c2 = compromisso("Beto", null, conversaDe(CLI2, "Beto"), sexta(11, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 19, 59, 59));
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(c1, "confirmacao")).isEqualTo("enviada");
		assertThat(motivoDoEnvio(c2, "confirmacao")).isEqualTo("janela");
		var aviso = enviadasAo(GRUPO_INTERNO);
		assertThat(aviso).hasSize(1);
		assertThat(aviso.getFirst()).contains("janela de envio fechou").doesNotContain("limite diário");
	}

	@Test
	void c6_com_o_teto_atingido_fica_teto_e_o_aviso_fala_do_limite_diario() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		for (int i = 0; i < 40; i++) {
			long dummy = compromisso("Antigo " + i, null, null, emSp(1, 8, 0).plus(Duration.ofMinutes(i)), "atendido");
			semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + dummy
					+ ", 'confirmacao', '" + emSp(1, 8, 0).plus(Duration.ofMinutes(i)) + "', '" + emSp(15, 9, 0) + "', 'enviada')");
		}
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		laco.voltarEmCadaCliente();
		assertThat(motivoDoEnvio(c, "confirmacao")).isEqualTo("teto");
		assertThat(enviadasAo(GRUPO_INTERNO).getFirst()).contains("limite diário");
	}

	@Test
	void c6_aviso_da_janela_que_falhou_adia_o_pulo_e_na_volta_seguinte_avisa_e_pula() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		evo.roteiroDoSendText("400");
		laco.voltarEmCadaCliente();
		assertThat(linhasDeEnvio(c, "confirmacao")).as("o aviso falhou: ainda não foi dado por pulado").isEmpty();
		laco.voltarEmCadaCliente();
		assertThat(motivoDoEnvio(c, "confirmacao")).isEqualTo("janela");
		assertThat(enviadasAo(GRUPO_INTERNO)).as("a tentativa que falhou e a que saiu").hasSize(2);
	}
}
