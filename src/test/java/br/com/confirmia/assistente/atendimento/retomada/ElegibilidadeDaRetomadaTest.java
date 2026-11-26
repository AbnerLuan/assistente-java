package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/**
 * CAV.5: cada condição de inelegibilidade da D2, uma por vez. O controle (a mesma conversa, sem a condição) tem de enviar, senão "não saiu nada" seria
 * vazio. O relógio vai direto para a quarta 12:00 (a 1ª tentativa venceu na terça e a janela está aberta).
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(300)
class ElegibilidadeDaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	@Test
	void cav5_0_controle_a_conversa_sem_nenhuma_condicao_envia_uma_retomada() {
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi! Ainda posso te ajudar?");
	}

	@ParameterizedTest
	@ValueSource(strings = {"humano", "silenciada", "sombra", "desligado", "bloqueado", "ultima_do_contato", "grupo", "nao_autorizada", "sem_destino",
			"numero_inativo", "numero_desconectado", "marca_sem_retomada", "retomada_desligada_no_numero", "sem_config_de_retomada", "so_a_ia_escreveu",
			"sem_mensagens", "sem_linha_de_estado", "ultima_e_do_atendente_humano_mas_estado_humano", "tentativas_vazias"})
	void cav5_1_cada_condicao_de_inelegibilidade_impede_a_retomada(String condicao) {
		long c = retomavel(CLI);
		switch (condicao) {
			case "humano" -> jdbc.sql("UPDATE atendimento_conversa SET estado = 'humano' WHERE conversa_id = ?").param(c).update();
			case "silenciada" -> jdbc.sql("UPDATE atendimento_conversa SET estado = 'silenciada' WHERE conversa_id = ?").param(c).update();
			case "sombra" -> config(numA, "modo", "sombra");
			case "desligado" -> config(numA, "modo", "desligado");
			case "bloqueado" -> jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, criado_em) VALUES (?, ?, ?)")
					.params(numA, CLI, F.format(SEGUNDA_1830)).update();
			case "ultima_do_contato" -> semearMensagem(c, "user", "e aí, ainda vai responder?", F.format(SEGUNDA_1830.plusMinutes(5)));
			case "grupo" -> jdbc.sql("UPDATE conversa SET tipo_jid = 'grupo' WHERE id = ?").param(c).update();
			case "nao_autorizada" -> jdbc.sql("UPDATE conversa SET autorizada = false WHERE id = ?").param(c).update();
			case "sem_destino" -> jdbc.sql("UPDATE conversa SET destino_tipo = NULL, destino_modulo = NULL WHERE id = ?").param(c).update();
			case "numero_inativo" -> jdbc.sql("UPDATE numero SET ativo = false WHERE id = ?").param(numA).update();
			case "numero_desconectado" -> jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numA).update();
			case "marca_sem_retomada" -> jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'painel', ?)")
					.params(numA, CLI, F.format(SEGUNDA_1830)).update();
			case "retomada_desligada_no_numero" -> jdbc.sql("UPDATE retomada_config SET ligada = false WHERE numero_id = ?").param(numA).update();
			case "sem_config_de_retomada" -> jdbc.sql("DELETE FROM retomada_config WHERE numero_id = ?").param(numA).update();
			case "so_a_ia_escreveu" -> jdbc.sql("DELETE FROM mensagem WHERE conversa_id = ? AND papel = 'user'").param(c).update();
			case "sem_mensagens" -> jdbc.sql("DELETE FROM mensagem WHERE conversa_id = ?").param(c).update();
			case "sem_linha_de_estado" -> jdbc.sql("DELETE FROM atendimento_conversa WHERE conversa_id = ?").param(c).update();
			case "ultima_e_do_atendente_humano_mas_estado_humano" -> {
				jdbc.sql("UPDATE atendimento_conversa SET estado = 'humano' WHERE conversa_id = ?").param(c).update();
				semearMensagem(c, "atendente", "Aqui é a Ju, já te respondo.", F.format(SEGUNDA_1830.plusMinutes(1)));
			}
			case "tentativas_vazias" -> jdbc.sql("UPDATE retomada_config SET tentativas_json = '[]'::jsonb WHERE numero_id = ?").param(numA).update();
			default -> throw new IllegalArgumentException(condicao);
		}
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as(condicao).isZero();
		assertThat(laco.voltar()).as(condicao + ", de novo").isZero();
		assertThat(envios()).as(condicao).isEmpty();
		assertThat(reservas()).as(condicao).isZero();
	}

	@Test
	void cav5_2_a_ultima_mensagem_do_contato_ha_mais_de_30_dias_nao_retoma() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime inicio = QUARTA_12H.minusDays(31);
		semearMensagem(c, "user", "oi", F.format(inicio.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		assertThat(envios()).isEmpty();
	}

	@Test
	void cav5_3_a_ultima_mensagem_do_contato_ha_29_dias_ainda_retoma() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		// o contato escreveu há 29 dias e a clínica respondeu há 30 h (a 1ª tentativa venceu há 6 h): a idade é a do contato
		LocalDateTime inicio = QUARTA_12H.minusHours(30);
		semearMensagem(c, "user", "oi", F.format(QUARTA_12H.minusDays(29)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
	}

	@Test
	void cav5_4_so_a_ultima_mensagem_decide_o_contato_que_respondeu_e_depois_a_ia_respondeu_volta_a_ser_elegivel() {
		long c = retomavel(CLI);
		semearMensagem(c, "user", "e o valor?", F.format(SEGUNDA_1830.plusMinutes(10)));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("o contato escreveu por último").isZero();
		semearMensagem(c, "assistant", "R$ 900.", F.format(QUARTA_12H.minusHours(30)));
		assertThat(laco.voltar()).as("a IA respondeu depois e o contato sumiu").isEqualTo(1);
	}

	@Test
	void cav5_5_a_conversa_em_humano_que_volta_para_ia_depois_pode_ser_retomada() {
		long c = retomavel(CLI);
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'humano' WHERE conversa_id = ?").param(c).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia' WHERE conversa_id = ?").param(c).update();
		assertThat(laco.voltar()).isEqualTo(1);
	}
}
