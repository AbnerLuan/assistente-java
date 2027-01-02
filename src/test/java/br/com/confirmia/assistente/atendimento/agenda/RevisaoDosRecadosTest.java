package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.RecadoNoCanal;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Os achados da revisão do recado (spec AGD): prazo, horário já começado, um envio por pessoa, o "sim" solto, o ritmo e o relatório. */
class RevisaoDosRecadosTest extends BaseDoAgente {

	private static final String BIA = "5542966660001" + SUFIXO;
	private static final String BIA_SEM_O_NONO = "554266660001" + SUFIXO;
	private static final String RUI = "5542966660002" + SUFIXO;

	@Autowired
	private AvisosAoDono avisosAoDono;
	@Autowired
	private EnvioNaConversa envioNaConversa;
	@Autowired
	private RecadoNoCanal recadoNoCanal;

	private List<String> aoCliente(String jid) {
		return aoTelefone(jid.substring(0, jid.indexOf('@')));
	}

	private List<String> aBia() {
		var tudo = new java.util.ArrayList<>(aoCliente(BIA));
		tudo.addAll(aoCliente(BIA_SEM_O_NONO));
		return tudo;
	}

	private void proporABiaERui(String texto) {
		clienteComHorario(90, BIA, "Bia Souza", 13);
		clienteComHorario(91, RUI, "Rui", 15);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda(texto)));
		donaDiz("avisa quem tem horário segunda");
	}

	private String citacao() {
		return jdbc.sql("SELECT proposta_wa_msg_id FROM agenda_recado ORDER BY id DESC LIMIT 1").query(String.class).single();
	}

	private void volta() {
		lacoDosRecados.voltarEmCadaCliente();
	}

	@Test
	void horario_que_ja_comecou_nao_recebe_e_aparece_no_relatorio() {
		relogio.definir(LocalDateTime.of(2026, 10, 19, 9, 50, 0));
		proporABiaERui("Aviso");
		donaDiz("sim");
		relogio.definir(LocalDateTime.of(2026, 10, 19, 10, 5, 0));
		enviarRecados();
		assertThat(aoCliente(BIA)).isEmpty();
		assertThat(aoCliente(RUI)).containsExactly("Aviso");
		assertThat(ultimaADona()).startsWith("Avisei 1 de 2.").contains("Bia Souza: o horário já começou");
	}

	@Test
	void passado_o_prazo_nada_mais_sai_mesmo_religando_dias_depois() {
		proporABiaERui("Aviso");
		donaDiz("sim");
		ligarAFuncao(false);
		volta();
		relogio.avancar(Duration.ofMinutes(61));
		volta();
		assertThat(estadoDoRecado()).isEqualTo("concluida");
		assertThat(recadosComTexto()).isZero();
		assertThat(aDona()).filteredOn(t -> t.startsWith("Avisei 0 de 2.")).hasSize(1);
		assertThat(ultimaADona()).contains("passou do prazo de envio");
		ligarAFuncao(true);
		relogio.avancar(Duration.ofDays(3));
		enviarRecados();
		assertThat(aoCliente(BIA)).isEmpty();
		assertThat(aoCliente(RUI)).isEmpty();
		assertThat(aDona()).filteredOn(t -> t.startsWith("Avisei")).hasSize(1);
	}

	@Test
	void a_limpeza_encerra_o_envio_parado() {
		proporABiaERui("Aviso");
		donaDiz("sim");
		retencao.expurgar(LocalDateTime.of(2026, 10, 16, 16, 0));
		assertThat(estadoDoRecado()).isEqualTo("concluida");
		assertThat(recadosComTexto()).isZero();
		assertThat(jdbc.sql("SELECT DISTINCT estado FROM agenda_recado_item").query(String.class).list()).containsExactly("pulada");
		enviarRecados();
		assertThat(aoCliente(BIA)).isEmpty();
	}

	@Test
	void a_mesma_pessoa_em_duas_conversas_recebe_uma_vez() {
		clienteComHorario(90, BIA, "Bia", 13);
		clienteComHorario(92, BIA_SEM_O_NONO, "Bia", 18);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
		assertThat(ultimaADona()).contains("Recebem (1)");
		donaDiz("sim");
		assertThat(ultimaADona()).contains("1 pessoa ");
		enviarRecados();
		enviarRecados();
		assertThat(aBia()).containsExactly("Aviso");
		assertThat(aoCliente(BIA)).as("a conversa do compromisso mais próximo").hasSize(1);
		assertThat(ultimaADona()).isEqualTo("Avisei 1 de 1.");
	}

	@Test
	void bloqueada_numa_conversa_nao_recebe_pela_outra() {
		clienteComHorario(90, BIA, "Bia", 13);
		clienteComHorario(92, BIA_SEM_O_NONO, "Bia", 18);
		semearAg("INSERT INTO bloqueio_contato (numero_id, jid, criado_em) VALUES (" + numA + ", '" + BIA_SEM_O_NONO + "', now())");
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
		donaDiz("sim");
		enviarRecados();
		assertThat(aBia()).isEmpty();
	}

	@Test
	void contato_na_lista_de_ignorados_nao_recebe() {
		clienteComHorario(90, BIA, "Bia", 13);
		semearAg("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) VALUES (" + numA + ", '5542966660001', now(), 'painel')");
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
		assertThat(ultimaADona()).contains("Bia (seg 19/10 10:00): ignorado");
		assertThat(contarDaAgenda("agenda_recado")).isZero();
		enviarRecados();
		assertThat(aoCliente(BIA)).isEmpty();
	}

	@Test
	void pergunta_nova_descarta_a_proposta_mesmo_quando_ela_nao_sai() {
		proporABiaERui("Aviso");
		evo.falhar("sendtext", "500");
		roteiro(ferramenta("responder", resp("Quer ver a terça?", true)));
		donaDiz("como está a semana?");
		assertThat(estadoDoRecado()).isEqualTo("cancelada");
	}

	@Test
	void depois_de_outra_mensagem_nossa_o_sim_solto_pede_citacao() {
		proporABiaERui("Aviso");
		roteiro(ferramenta("responder", resp("A terça está livre.", false)));
		donaDiz("como está a terça?");
		donaDiz("sim");
		assertThat(ultimaADona()).contains("citando a mensagem da proposta").contains("enviar recado");
		enviarRecados();
		assertThat(aoCliente(BIA)).isEmpty();
		assertThat(estadoDoRecado()).isEqualTo("aberta");
		donaDiz("Enviar recado.");
		enviarRecados();
		assertThat(aoCliente(BIA)).containsExactly("Aviso");
	}

	@Test
	void depois_de_uma_resposta_fixa_so_a_citacao_confirma() {
		proporABiaERui("Aviso");
		String proposta = citacao();
		postar("atend-a", msg(DONA).imagem("legenda", "image/jpeg"));
		assentar();
		donaDiz("sim");
		enviarRecados();
		assertThat(aoCliente(BIA)).isEmpty();
		postar("atend-a", msg(DONA).comContexto("sim", Map.of("stanzaId", proposta)));
		assentar();
		enviarRecados();
		assertThat(aoCliente(BIA)).containsExactly("Aviso");
	}

	private void confirmarCitando(String proposta) {
		assertThat(ultimaADona()).contains("citando a mensagem da proposta");
		assertThat(aoCliente(BIA)).isEmpty();
		postar("atend-a", msg(DONA).comContexto("sim", Map.of("stanzaId", proposta)));
		assentar();
		enviarRecados();
		assertThat(aoCliente(BIA)).containsExactly("Aviso");
	}

	@Test
	void mensagem_da_equipe_pelo_painel_retira_o_sim_solto() {
		long conversa = semearConversa(numA, DONA, "Dona", "humano");
		semearAg("DELETE FROM agenda_aviso_telefone", "INSERT INTO agenda_aviso_telefone (id, agenda_id, telefone, criado_em, opera) VALUES (1, 1, '" + DONA_TEL
				+ "', now(), true)");
		proporABiaERui("Aviso");
		String proposta = citacao();
		envioNaConversa.enviarNaConversa(conversa, "Oi, aqui é a equipe. Posso confirmar?", id -> 0L, Duration.ofSeconds(5), null);
		donaDiz("sim");
		enviarRecados();
		confirmarCitando(proposta);
	}

	@Test
	void aviso_da_agenda_ao_telefone_retira_o_sim_solto() {
		proporABiaERui("Aviso");
		String proposta = citacao();
		assertThat(avisosAoDono.enviarA(numA, new AvisosDaAgenda.Telefone(1, DONA_TEL, true), "A IA marcou um horário")).isTrue();
		donaDiz("sim");
		enviarRecados();
		confirmarCitando(proposta);
	}

	private static void comoSuperusuarioExecuta(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			s.execute(sql);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void se_a_marca_nao_sai_a_mensagem_sai_e_o_sim_solto_fica_suspenso() {
		long conversa = semearConversa(numA, DONA, "Dona", "humano");
		proporABiaERui("Aviso");
		String proposta = citacao();
		comoSuperusuarioExecuta("ALTER TABLE agenda_recado ADD CONSTRAINT falha_do_teste CHECK (sim_solto) NOT VALID");
		try {
			envioNaConversa.enviarNaConversa(conversa, "Mensagem comum da equipe", id -> 0L, Duration.ofSeconds(5), null);
		}
		finally {
			comoSuperusuarioExecuta("ALTER TABLE agenda_recado DROP CONSTRAINT falha_do_teste");
		}
		assertThat(aDona()).contains("Mensagem comum da equipe");
		assertThat(jdbc.sql("SELECT sim_solto FROM agenda_recado").query(Boolean.class).single()).as("o UPDATE falhou de fato").isTrue();
		donaDiz("sim");
		enviarRecados();
		confirmarCitando(proposta);
	}

	@Test
	void depois_de_um_reinicio_a_proposta_aberta_exige_citacao() {
		proporABiaERui("Aviso");
		String proposta = citacao();
		recadoNoCanal.afterSingletonsInstantiated();
		assertThat(jdbc.sql("SELECT sim_solto FROM agenda_recado").query(Boolean.class).single()).isFalse();
		donaDiz("sim");
		enviarRecados();
		confirmarCitando(proposta);
	}

	@Test
	void o_recado_sai_em_ritmo_curto_comecando_pelo_horario_mais_proximo() {
		proporABiaERui("Aviso");
		donaDiz("sim");
		volta();
		assertThat(aoCliente(BIA)).hasSize(1);
		assertThat(aoCliente(RUI)).isEmpty();
		vencer(9);
		volta();
		assertThat(aoCliente(RUI)).as("menos de 10 s").isEmpty();
		vencer(22);
		volta();
		assertThat(aoCliente(RUI)).as("até 30 s").hasSize(1);
	}

	@Test
	void o_relatorio_que_nao_saiu_e_tentado_de_novo_uma_vez_so() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
		donaDiz("sim");
		evo.sendTextDoDestino(DONA_TEL, "404");
		volta();
		assertThat(aoCliente(BIA)).hasSize(1);
		int tentadas = aDona().size();
		evo.sendTextDoDestino(DONA_TEL, "ok");
		volta();
		assertThat(aDona()).as("não insiste a cada volta").hasSize(tentadas);
		vencer(61);
		volta();
		assertThat(aDona()).hasSize(tentadas + 1);
		assertThat(ultimaADona()).isEqualTo("Avisei 1 de 1.");
		vencer(61);
		volta();
		assertThat(aDona()).hasSize(tentadas + 1);
	}

	@Test
	void com_nome_a_proposta_mostra_um_exemplo_preenchido() {
		proporABiaERui("Oi {nome}, até segunda.");
		assertThat(ultimaADona()).contains("Exemplo para Bia Souza: \"Oi Bia, até segunda.\"");
	}
}
