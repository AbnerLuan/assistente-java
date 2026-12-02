package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.DadosIniciaisDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;

/**
 * AG5b: os cinco achados baixos da revisão final da AG5 (CAG5b.1 a CAG5b.5) e os caminhos que faltavam com teste (CAG5b.6, 7 e 9). A Evolution é a falsa do loopback; o laço é chamado à
 * mão e o tempo anda só pelo relógio de teste.
 */
class AjustesFinaisDaAg5Test extends BaseDaConfirmacao {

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
	OperacoesDaAgenda operacoes;
	@Autowired
	EnvioNaConversa envioNaConversa;
	@Autowired
	EstadoDaConversa estadoDaConversa;
	@Autowired
	ElegibilidadeDoContato elegibilidade;
	@Autowired
	DadosIniciaisDaAgenda dados;

	private LacoDaConfirmacao novoLaco(ConsultasDaAgenda comConsultas, EnvioDoCompromisso comEnvio, AvisosDoDia comAvisos) {
		return new LacoDaConfirmacao(percurso, portao, comConsultas, enviosDaAgenda, freios, comEnvio, comAvisos, conversas, numeros, relogio, tarefas);
	}

	private long avisosReservados() {
		return jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'teto'").query(Long.class).single();
	}

	private void as(int dia, int hora, int minuto) {
		relogio.definir(LocalDateTime.of(2026, 10, dia, hora, minuto, 0));
	}

	// --- CAG5b.1: o aviso que falhou à noite não chega ao grupo de madrugada ---

	@Test
	void cag5b_1_aviso_que_falhou_as_20h_nao_e_tentado_de_madrugada_e_sai_na_abertura() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		as(15, 20, 0);
		evo.roteiroDoSendText("400");
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("a tentativa recusada das 20:00").hasSize(1);
		as(16, 3, 0);
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("de madrugada nada é tentado").hasSize(1);
		assertThat(avisosReservados()).isZero();
		as(16, 8, 0);
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(2);
		assertThat(enviadasAo(GRUPO_INTERNO).getLast()).contains("Ana");
		assertThat(avisosReservados()).isEqualTo(1);
	}

	// --- CAG5b.2: agenda sem número; falha no fechamento não derruba a volta ---

	@Test
	void cag5b_2_agenda_ativa_sem_numero_nao_lanca_no_fechamento() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		semearAg("DELETE FROM agenda_numero");
		as(15, 20, 0);
		assertThatCode(() -> assertThat(laco.voltar()).isZero()).doesNotThrowAnyException();
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
	}

	@Test
	void cag5b_2_falha_no_fechamento_nao_impede_o_aviso_do_numero() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		as(15, 20, 0);
		evo.roteiroDoSendText("400");
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		var consultasQuebradas = mock(ConsultasDaAgenda.class, delegatesTo(consultas));
		doThrow(new IllegalStateException("falha do banco")).when(consultasQuebradas).paraConfirmar(anyLong(), any());
		var quebrado = novoLaco(consultasQuebradas, envioDoCompromisso, avisos);
		as(15, 20, 1);
		assertThatCode(quebrado::voltar).doesNotThrowAnyException();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("o aviso do número segue").hasSize(2);
	}

	// --- CAG5b.3: o fechamento mantém o motivo real do compromisso sem alvo ---

	@Test
	void cag5b_3_compromisso_sem_alvo_fica_com_o_motivo_real_e_nao_entra_no_aviso_de_limite() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long invalido = compromisso("Telefone Ruim", "12345678", null, sexta(9, 0), "marcado");
		long semTelefone = compromisso("Sem Telefone", null, null, sexta(10, 0), "marcado");
		long normal = compromisso("Ana Normal", null, conversaDe(CLI, "Ana"), sexta(11, 0), "marcado");
		long grupoDoZap = conversaDe("120363000000000001@g.us", "Grupo");
		semearAg("UPDATE conversa SET tipo_jid = 'grupo' WHERE id = " + grupoDoZap);
		long deGrupo = compromisso("Conversa Grupo", null, grupoDoZap, sexta(12, 0), "marcado");
		as(15, 20, 0);
		laco.voltarEmCadaCliente();
		assertThat(motivoDoEnvio(invalido, "confirmacao")).isEqualTo("telefone_invalido");
		assertThat(motivoDoEnvio(semTelefone, "confirmacao")).isEqualTo("sem_telefone");
		assertThat(motivoDoEnvio(normal, "confirmacao")).isEqualTo("janela");
		assertThat(motivoDoEnvio(deGrupo, "confirmacao")).isEqualTo("conversa_indisponivel");
		var grupo = enviadasAo(GRUPO_INTERNO);
		assertThat(grupo).hasSize(1);
		assertThat(grupo.getFirst()).contains("Ana Normal").doesNotContain("Telefone Ruim").doesNotContain("Sem Telefone").doesNotContain("Conversa Grupo");
	}

	// --- CAG5b.4: laço parado no fechamento: a primeira volta antes da abertura fecha o dia ---

	@Test
	void cag5b_4_laco_parado_das_20h_as_3h_fecha_o_dia_e_o_aviso_sai_na_abertura() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		as(16, 3, 0);
		long antigo = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long recente = compromissoCriadoEm("Bia", null, conversaDe(CLI2, "Bia"), sexta(11, 0), "marcado", relogio.instant().minusSeconds(7200));
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(antigo, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(antigo, "confirmacao")).isEqualTo("janela");
		assertThat(linhasDeEnvio(recente, "confirmacao")).as("criado há 2 h: a regra das 24 h nunca o confirmaria").isEmpty();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("de madrugada o aviso espera").isEmpty();
		as(16, 8, 0);
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		assertThat(enviadasAo(GRUPO_INTERNO).getFirst()).contains("Ana").doesNotContain("Bia");
	}

	@Test
	void cag5b_4_o_aviso_do_fechamento_atrasado_nao_consome_o_aviso_das_20h_do_mesmo_dia() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		as(16, 3, 0);
		long hoje = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		long amanha = compromisso("Caio", null, conversaDe(CLI2, "Caio"), emSp(17, 10, 0), "marcado");
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(hoje, "confirmacao")).isEqualTo("pulada");
		assertThat(jdbc.sql("SELECT reservada_em FROM agenda_envio WHERE compromisso_id = ? AND tipo = 'confirmacao'").param(hoje)
				.query((rs, i) -> rs.getTimestamp("reservada_em").toInstant()).single()).as("o pulo vale na hora de fechar da véspera")
				.isEqualTo(emSp(15, 20, 0));
		as(16, 8, 0);
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		assertThat(enviadasAo(GRUPO_INTERNO).getLast()).contains("Ana").doesNotContain("Caio");
		as(16, 20, 0);
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(amanha, "confirmacao")).isEqualTo("pulada");
		assertThat(enviadasAo(GRUPO_INTERNO)).as("o aviso das 20:00 sai, o da abertura não o consumiu").hasSize(2);
		assertThat(enviadasAo(GRUPO_INTERNO).getLast()).contains("Caio").doesNotContain("Ana");
		as(16, 20, 1);
		laco.voltarEmCadaCliente();
		as(16, 21, 0);
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("cada aviso uma vez só").hasSize(2);
	}

	// --- CAG5b.5: exceção no aviso não tira a vez do número ---

	@Test
	void cag5b_5_excecao_no_aviso_dos_pulados_nao_tira_a_vez_do_numero() {
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var avisosQuebrados = mock(AvisosDoDia.class, delegatesTo(avisos));
		doThrow(new IllegalStateException("falha")).when(avisosQuebrados).puladosDoDia(any(), anyLong(), any(), any());
		var quebrado = novoLaco(consultas, envioDoCompromisso, avisosQuebrados);
		assertThat(quebrado.voltar()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// --- CAG5b.6: aviso incerto nunca é reenviado ---

	@Test
	void cag5b_6_aviso_incerto_do_fechamento_nunca_e_reenviado() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		as(15, 20, 0);
		evo.roteiroDoSendText("500");
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'teto'").query(Long.class).single()).isEqualTo(1);
		for (int i = 1; i <= 3; i++) {
			as(15, 20, i);
			laco.voltarEmCadaCliente();
		}
		as(16, 8, 0);
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("a reserva incerta nunca volta ao grupo").hasSize(1);
		assertThat(avisosReservados()).isEqualTo(1);
	}

	// --- CAG5b.7: teto e número parado no mesmo aviso: o texto misto ---

	@Test
	void cag5b_7_teto_e_numero_parado_no_mesmo_fechamento_dao_o_texto_misto() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long porTeto = compromisso("Ana Teto", null, conversaDe(CLI, "Ana"), sexta(9, 0), "marcado");
		long porParado = compromisso("Bia Parada", null, conversaDe(CLI2, "Bia"), sexta(10, 0), "marcado");
		as(15, 20, 0);
		enviosDaAgenda.registrarPulado(porTeto, numA, "confirmacao", sexta(9, 0), "teto");
		enviosDaAgenda.registrarPulado(porParado, numA, "confirmacao", sexta(10, 0), "numero_parado");
		laco.voltarEmCadaCliente();
		var grupo = enviadasAo(GRUPO_INTERNO);
		assertThat(grupo).hasSize(1);
		assertThat(grupo.getFirst()).contains("limite diário, janela de envio fechada ou número fora do ar").contains("Ana Teto").contains("Bia Parada");
	}

	// --- CAG5b.9: o ritmo do número é registrado mesmo se o banco falhar ao fechar a reserva ---

	@Test
	void cag5b_9_falha_do_banco_ao_concluir_a_reserva_nao_esquece_o_ritmo_do_numero() {
		compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		var enviosQuebrados = mock(EnviosDaAgenda.class, delegatesTo(enviosDaAgenda));
		doThrow(new IllegalStateException("falha do banco")).when(enviosQuebrados).concluirDoCompromisso(anyLong(), any(), any(), any());
		var freiosEspiao = spy(freios);
		var envio = new EnvioDoCompromisso(consultas, enviosQuebrados, operacoes, envioNaConversa, estadoDaConversa, conversas, elegibilidade, freiosEspiao,
				portao, dados,
				relogio);
		var quebrado = novoLaco(consultas, envio, avisos);
		assertThat(quebrado.voltar()).as("a mensagem foi ao POST").isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		verify(freiosEspiao).depoisDoEnvio(eq(numA), eq(true), any());
	}
}
