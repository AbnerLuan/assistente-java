package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;
import ch.qos.logback.classic.Level;

/**
 * Spec 18b, D7 (CA18.10) no PESSOAL: {@code ExpurgoDiario#ciclo()} com o RelogioDeTeste em 2026-11-21 12:00. Portado de
 * {@code py:tests/webhook/test_spec02_canal.py::test_expurgo_7_e_30_dias} e {@code test_laco_de_expurgo_sobrevive_a_erro}, dos
 * {@code test_spec19_expurgo_diario_*} e dos {@code test_ca30_6_expurgo_diario_*}. A parte da assistente tecnica nao entra (D1).
 */
@Timeout(60)
class ExpurgoDiarioPessoalTest extends ExpurgoDiarioBase {

	@MockitoSpyBean
	private RepositorioDaCentral central;

	@org.springframework.beans.factory.annotation.Autowired
	private org.springframework.context.ApplicationContext contexto;

	@Test
	void ca21b_4_no_pessoal_nao_ha_assistente_tecnica_e_o_historico_nao_e_tocado() {
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) "
				+ "VALUES ('f', NULL, 'master', 'user', 'velha', ?)").param(ha(120, SEGUNDOS)).update();
		expurgo.ciclo();
		assertThat(contexto.getBeanNamesForType(br.com.confirmia.assistente.atendimento.assistente.AssistenteTecnica.class)).isEmpty();
		assertThat(contar("assistente_tecnica_mensagem")).isEqualTo(1);
		assertThat(mensagensDoLog(Level.INFO)).noneMatch(m -> m.contains("assistente técnica"));
	}

	private void eventoHa(String id, Duration idade) {
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, ?, ?)")
				.params(numeroId(), id, LocalDateTime.now(relogio).minus(idade).format(SEGUNDOS)).update();
	}

	private void enviadaHa(String id, Duration idade) {
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, ?, NULL, ?)")
				.params(numeroId(), id, LocalDateTime.now(relogio).minus(idade).format(SEGUNDOS)).update();
	}

	@Test
	void ca18_10_apaga_o_evento_de_8_dias_e_mantem_o_de_6_e_a_enviada_de_31_e_mantem_a_de_29() {
		evento("e8", 8);
		evento("e6", 6);
		enviada("m31", 31);
		enviada("m29", 29);
		expurgo.ciclo();
		assertThat(ids("SELECT wa_msg_id FROM webhook_evento")).containsExactly("e6");
		assertThat(ids("SELECT wa_msg_id FROM mensagem_enviada")).containsExactly("m29");
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 evento(s) do webhook e 1 envio(s) antigos apagados (cliente 1)");
	}

	@Test
	void ca18_10_loga_o_info_com_as_duas_contagens_mesmo_quando_sao_zero() {
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 0 evento(s) do webhook e 0 envio(s) antigos apagados (cliente 1)");
	}

	@Test
	void ca18_10_a_fronteira_e_de_7_dias_para_o_evento_e_de_30_para_a_enviada() {
		eventoHa("passou", Duration.ofDays(7).plusMinutes(1));
		eventoHa("quase", Duration.ofDays(7).minusMinutes(1));
		enviadaHa("passou", Duration.ofDays(30).plusMinutes(1));
		enviadaHa("quase", Duration.ofDays(30).minusMinutes(1));
		expurgo.ciclo();
		assertThat(ids("SELECT wa_msg_id FROM webhook_evento")).containsExactly("quase");
		assertThat(ids("SELECT wa_msg_id FROM mensagem_enviada")).containsExactly("quase");
	}

	@Test
	void ca18_10_o_expurgo_e_idempotente_e_o_relogio_manda() {
		evento("e8", 8);
		expurgo.ciclo();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 evento(s) do webhook e 0 envio(s) antigos apagados (cliente 1)")
				.contains("Expurgo: 0 evento(s) do webhook e 0 envio(s) antigos apagados (cliente 1)");
		evento("novo", 0);
		relogio.avancar(Duration.ofDays(8));
		expurgo.ciclo();
		assertThat(contar("webhook_evento")).isZero();
	}

	@Test
	void ca18_10_o_expurgo_libera_o_reprocessamento_de_um_evento_antigo() {
		evento("ANTIGO", 8);
		expurgo.ciclo();
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, 'ANTIGO', ?)")
				.params(numeroId(), ha(0, SEGUNDOS)).update();
		assertThat(contar("webhook_evento")).isEqualTo(1);
	}

	@Test
	void ca18_10_no_pessoal_chama_expurgar_lembretes_e_expurgar_revisoes_e_apaga_so_os_antigos() {
		lembreteDaCentral(1, 120);
		lembreteDaCentral(2, 10);
		revisaoDaCentral("2024-01", 450);
		revisaoDaCentral("2026-09", 10);
		expurgo.ciclo();
		verify(central).expurgarLembretes();
		verify(central).expurgarRevisoes();
		assertThat(ids("SELECT pendencia_id FROM central_lembrete")).containsExactly("2");
		assertThat(ids("SELECT competencia FROM central_revisao")).containsExactly("2026-09");
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 lembrete(s) da Central antigos apagados (cliente 1)")
				.contains("Expurgo: 1 revisão(ões) da Central antigas apagadas (cliente 1)");
	}

	@Test
	void ca18_10_lembretes_e_revisoes_so_logam_quando_apagam_algo() {
		lembreteDaCentral(2, 10);
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.INFO)).noneMatch(m -> m.contains("da Central"));
	}

	@Test
	void ca18_10_apaga_o_log_servidor_de_8_dias_e_mantem_o_de_6() {
		logAntigo("de 8 dias", 8);
		logAntigo("de 6 dias", 6);
		expurgo.ciclo();
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).containsExactly("de 6 dias");
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 registro(s) de log antigos apagados");
	}

	@Test
	void ca18_10_log_servidor_sem_nada_antigo_nao_loga_o_info() {
		logAntigo("de 6 dias", 6);
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.INFO)).noneMatch(m -> m.contains("registro(s) de log"));
	}

	// --- uma parte que lanca nao impede as outras ---

	@Test
	void ca18_10_dedupe_que_lanca_loga_o_error_e_as_outras_partes_rodam() {
		lembreteDaCentral(1, 120);
		revisaoDaCentral("2024-01", 450);
		logAntigo("de 8 dias", 8);
		doThrow(new IllegalStateException("banco travado")).when(bancoDoWebhook).expurgarDedupe();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário (cliente 1)");
		assertThat(contar("central_lembrete")).isZero();
		assertThat(contar("central_revisao")).isZero();
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
	}

	@Test
	void ca18_10_lembretes_que_lanca_loga_o_error_e_as_revisoes_e_os_logs_rodam() {
		revisaoDaCentral("2024-01", 450);
		logAntigo("de 8 dias", 8);
		evento("e8", 8);
		doThrow(new IllegalStateException("tabela trancada")).when(central).expurgarLembretes();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário dos lembretes da Central (cliente 1)");
		assertThat(contar("central_revisao")).isZero();
		assertThat(contar("webhook_evento")).isZero();
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
	}

	@Test
	void ca18_10_revisoes_que_lanca_loga_o_error_e_os_logs_rodam() {
		logAntigo("de 8 dias", 8);
		doThrow(new IllegalStateException("tabela trancada")).when(central).expurgarRevisoes();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário das revisões da Central (cliente 1)");
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
	}

	@Test
	void ca18_10_logs_que_lanca_loga_o_error_e_o_resto_ja_rodou() {
		evento("e8", 8);
		lembreteDaCentral(1, 120);
		doThrow(new IllegalStateException("disco cheio")).when(repositorioDeLogs).expurgar();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário dos logs do servidor");
		assertThat(contar("webhook_evento")).isZero();
		assertThat(contar("central_lembrete")).isZero();
	}

	@Test
	void ca18_10_todas_as_partes_lancando_dao_quatro_errors_e_o_ciclo_nao_levanta() {
		doThrow(new IllegalStateException("1")).when(bancoDoWebhook).expurgarDedupe();
		doThrow(new IllegalStateException("2")).when(central).expurgarLembretes();
		doThrow(new IllegalStateException("3")).when(central).expurgarRevisoes();
		doThrow(new IllegalStateException("4")).when(repositorioDeLogs).expurgar();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário (cliente 1)",
				"Falha no expurgo diário dos lembretes da Central (cliente 1)", "Falha no expurgo diário das revisões da Central (cliente 1)",
				"Falha no expurgo diário dos logs do servidor");
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 24, 25, 72})
	void ca18_10_com_a_chave_em_false_nada_roda_sozinho_nem_com_o_tempo_andando(int horas) throws Exception {
		evento("e8", 8);
		relogio.avancar(Duration.ofHours(horas));
		Thread.sleep(300);
		assertThat(contar("webhook_evento")).isEqualTo(1);
		verify(central, never()).expurgarLembretes();
		verify(bancoDoWebhook, never()).expurgarDedupe();
	}
}
