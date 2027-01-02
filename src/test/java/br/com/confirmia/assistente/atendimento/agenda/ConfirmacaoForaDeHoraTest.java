package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/** Segunda revisão do recado: um "sim" escrito antes de a proposta existir não confirma, ninguém recebe de novo, o @lid falha fechado e o relatório não fica preso. */
class ConfirmacaoForaDeHoraTest extends BaseDoAgente {

	private static final String BIA = "5542966660001" + SUFIXO;

	@Autowired
	private EnvioNaConversa envioNaConversa;
	@MockitoSpyBean
	private AgendaPeloGrupo canal;
	@MockitoSpyBean
	private ConsultasDaAgenda consultas;

	private List<String> aBia() {
		return aoTelefone("5542966660001");
	}

	private String citacao() {
		return jdbc.sql("SELECT proposta_wa_msg_id FROM agenda_recado ORDER BY id DESC LIMIT 1").query(String.class).single();
	}

	private void propor() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
	}

	private void naoEnviouEPediuCitacao() {
		assertThat(ultimaADona()).contains("citando a mensagem da proposta");
		enviarRecados();
		assertThat(aBia()).isEmpty();
	}

	/** Posta o pedido, segura o envio da proposta, posta o que vem depois e só então solta. */
	private void comAPropostaPresa(Runnable pedido, Runnable enquantoSai) {
		var presa = evo.segurar("sendtext");
		pedido.run();
		presa.aguardarChegada();
		enquantoSai.run();
		relogio.avancar(Duration.ofSeconds(3));
		presa.soltar();
		assentar();
	}

	@Test
	void o_sim_postado_antes_de_a_proposta_sair_nao_confirma_e_a_citacao_confirma() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		comAPropostaPresa(() -> postar("atend-a", msg(DONA).texto("avisa segunda")), () -> postar("atend-a", msg(DONA).texto("pode")));
		naoEnviouEPediuCitacao();
		postar("atend-a", msg(DONA).comContexto("pode", Map.of("stanzaId", citacao())));
		assentar();
		enviarRecados();
		assertThat(aBia()).containsExactly("Aviso");
	}

	@Test
	void o_sim_que_esperava_nao_confirma_a_proposta_que_trocou_a_anterior() {
		propor();
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Outro aviso")));
		comAPropostaPresa(() -> postar("atend-a", msg(DONA).texto("troca o texto")), () -> postar("atend-a", msg(DONA).texto("enviar recado")));
		naoEnviouEPediuCitacao();
	}

	@Test
	void no_grupo_o_agenda_sim_que_esperava_nao_confirma() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		comAPropostaPresa(() -> postar("atend-a", msg(GRUPO_INTERNO).participant(MEMBRO).texto("agenda avisa segunda")),
				() -> postar("atend-a", msg(GRUPO_INTERNO).participant(MEMBRO).texto("agenda sim")));
		assertThat(aoGrupo().getLast()).contains("citando a mensagem da proposta");
		enviarRecados();
		assertThat(aBia()).isEmpty();
		equipeDiz("agenda sim");
		enviarRecados();
		assertThat(aBia()).containsExactly("Aviso");
	}

	@Test
	void o_audio_que_esperava_nao_confirma() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		evo.midia("bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		br.com.confirmia.assistente.agentes.PonteDasFalsas.transcritorDevolver("Confirmo.");
		comAPropostaPresa(() -> postar("atend-a", msg(DONA).texto("avisa segunda")), () -> postar("atend-a", msg(DONA).audio(5)));
		naoEnviouEPediuCitacao();
	}

	@Test
	void o_reprocesso_usa_a_chegada_gravada_do_evento() {
		semearAg("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, tentativas, tentativa_em) VALUES (" + numA
				+ ", 'AGD-ANTIGA', '2026-10-16T17:00:00Z', 'recebido', 1, '2026-10-16T17:00:00Z')");
		propor();
		postar("atend-a", msg(DONA, "AGD-ANTIGA").texto("sim"));
		assentar();
		naoEnviouEPediuCitacao();
	}

	@Test
	void mensagem_escrita_antes_da_proposta_e_entregue_depois_nao_confirma() {
		propor();
		var atrasada = msg(DONA).texto("sim");
		atrasada.timestamp(relogio.instant().minusSeconds(600).getEpochSecond());
		postarJson("atend-a", atrasada.json());
		assentar();
		naoEnviouEPediuCitacao();
	}

	@Test
	void o_nao_solto_cancela_mesmo_escrito_antes() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		comAPropostaPresa(() -> postar("atend-a", msg(DONA).texto("avisa segunda")), () -> postar("atend-a", msg(DONA).texto("não")));
		assertThat(estadoDoRecado()).isEqualTo("cancelada");
	}

	@Test
	void envio_a_um_lid_faz_exigir_citacao() {
		long semTelefone = semearConversa(numA, "123456789012345@lid", "Sem telefone", "humano");
		propor();
		envioNaConversa.enviarNaConversa(semTelefone, "Oi", id -> 0L, Duration.ofSeconds(5), null);
		donaDiz("sim");
		naoEnviouEPediuCitacao();
	}

	@Test
	void pessoa_que_ja_tem_envio_nao_recebe_de_novo() {
		clienteComHorario(90, BIA, "Bia", 13);
		clienteComHorario(92, BIA, "Bia", 18);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
		donaDiz("sim");
		semearAg("UPDATE agenda_recado_item SET estado = 'enviada' WHERE compromisso_id = 92");
		enviarRecados();
		assertThat(aBia()).isEmpty();
		assertThat(ultimaADona()).isEqualTo("Avisei 1 de 1.");
	}

	private String relatorio() {
		return jdbc.sql("SELECT coalesce(relatorio, '-') FROM agenda_recado").query(String.class).single();
	}

	@Test
	void falha_antes_de_mandar_o_relatorio_deixa_ele_para_depois() {
		propor();
		donaDiz("sim");
		recados.esquecerOsEnvios();
		doThrow(new IllegalStateException("x")).when(consultas).compromisso(anyLong());
		lacoDosRecados.voltarEmCadaCliente();
		assertThat(relatorio()).isEqualTo("pendente");
		doCallRealMethod().when(consultas).compromisso(anyLong());
		vencer(61);
		lacoDosRecados.voltarEmCadaCliente();
		assertThat(relatorio()).isEqualTo("enviada");
		assertThat(ultimaADona()).startsWith("Avisei 0 de 1.");
	}

	@Test
	void falha_durante_o_envio_do_relatorio_nao_repete_nem_deixa_preso() {
		propor();
		donaDiz("sim");
		doThrow(new IllegalStateException("x")).when(canal).dizer(anyLong(), anyString(), startsWith("Avisei"));
		enviarRecados();
		assertThat(aBia()).containsExactly("Aviso");
		assertThat(relatorio()).isEqualTo("-");
		doCallRealMethod().when(canal).dizer(anyLong(), anyString(), any());
		vencer(61);
		lacoDosRecados.voltarEmCadaCliente();
		assertThat(aDona()).noneMatch(t -> t.startsWith("Avisei"));
	}
}
