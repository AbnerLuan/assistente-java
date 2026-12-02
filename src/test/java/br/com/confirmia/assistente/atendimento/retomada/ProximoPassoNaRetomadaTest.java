package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/**
 * A condição 7 da D2 (a que a VR deixou para a VP, que cria a tabela): a conversa com próximo passo {@code pre_agendado} ou {@code marcado} depois da
 * última mensagem do contato não recebe retomada, porque o objetivo já foi cumprido; {@code cancelado}, ou o resumo de antes de uma mensagem nova do
 * contato, não impede.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(300)
class ProximoPassoNaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	private void proximoPasso(long conversa, String situacao, LocalDateTime criadoEm) {
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, 'Maria', 'limpeza de pele', 'terça', ?, ?, ?)")
				.params(conversa, numA, "msg-" + situacao + criadoEm, situacao, F.format(criadoEm), F.format(criadoEm)).update();
	}

	@ParameterizedTest
	@ValueSource(strings = {"pre_agendado", "marcado"})
	void cav5_7_com_proximo_passo_depois_da_ultima_mensagem_do_contato_nao_retoma(String situacao) {
		long c = retomavel(CLI);
		// o contato escreveu 30 min antes das 18:30; o pré-agendamento nasceu na resposta a ele
		proximoPasso(c, situacao, SEGUNDA_1830.minusMinutes(20));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as(situacao).isZero();
		assertThat(laco.voltar()).as(situacao + ", de novo").isZero();
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
	}

	@Test
	void cav5_7_com_o_proximo_passo_cancelado_a_conversa_continua_elegivel() {
		long c = retomavel(CLI);
		proximoPasso(c, "cancelado", SEGUNDA_1830.minusMinutes(20));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi! Ainda posso te ajudar?");
	}

	@Test
	void cav5_7_o_proximo_passo_de_antes_de_uma_mensagem_nova_do_contato_nao_impede_a_retomada_da_nova_sequencia() {
		long c = retomavel(CLI);
		proximoPasso(c, "pre_agendado", SEGUNDA_1830.minusMinutes(20));
		// depois do pré-agendamento o contato voltou a escrever e a IA respondeu: o objetivo de agora é outro
		semearMensagem(c, "user", "mudei de ideia, quero outro dia", F.format(SEGUNDA_1830.plusHours(1)));
		semearMensagem(c, "assistant", "Claro, qual dia fica bom?", F.format(SEGUNDA_1830.plusHours(1).plusMinutes(5)));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
	}

	@Test
	void cav5_7_o_proximo_passo_de_outra_conversa_nao_impede_esta() {
		long c = retomavel(CLI);
		long outra = retomavel(numA, CLI2, SEGUNDA_1830);
		proximoPasso(outra, "pre_agendado", SEGUNDA_1830.minusMinutes(20));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM retomada_envio WHERE conversa_id = ?").param(c).query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM retomada_envio WHERE conversa_id = ?").param(outra).query(Long.class).single()).isZero();
	}

	/** CAG4.15: o próximo passo que a agenda grava na marcação da IA (referência {@code agenda:<compromisso>}) também segura a retomada; cancelado, ela volta. */
	@Test
	void cag4_15_a_marcacao_da_ia_na_agenda_nao_e_retomada_e_o_cancelamento_devolve_a_conversa() {
		long c = retomavel(CLI);
		jdbc.sql(
				"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, inicio, evento_id, criado_em, atualizado_em) "
						+ "VALUES (?, ?, 'WA-AGENDA-1', 'Maria', 'Corte', 'segunda, 19/10, às 15:00', 'marcado', ?, 'agenda:7', ?, ?)")
				.params(c, numA, F.format(QUARTA_12H.plusDays(5)), F.format(SEGUNDA_1830.minusMinutes(20)), F.format(SEGUNDA_1830.minusMinutes(20))).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("com a marcação da agenda").isZero();
		assertThat(envios()).isEmpty();

		jdbc.sql("UPDATE proximo_passo SET situacao = 'cancelado' WHERE evento_id = 'agenda:7'").update();
		assertThat(laco.voltar()).as("depois do cancelamento").isEqualTo(1);
	}
}
