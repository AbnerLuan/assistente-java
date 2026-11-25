package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.assistente.AssistenteTecnica;
import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;
import ch.qos.logback.classic.Level;

/**
 * Spec 18b, D7 (CA18.10) no ATENDIMENTO: o ciclo roda o dedupe do webhook e o expurgo do log_servidor, mas
 * {@code expurgarLembretes()}/{@code expurgarRevisoes()} (so PESSOAL) nao sao chamados. Spec 21b: a assistente tecnica entra
 * (90 dias), depois dos logs, no seu proprio try.
 */
@Timeout(60)
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class ExpurgoDiarioAtendimentoTest extends ExpurgoDiarioBase {

	@Autowired
	private ApplicationContext contexto;
	@org.springframework.test.context.bean.override.mockito.MockitoSpyBean
	private AssistenteTecnica assistente;

	private void mensagemDaAssistente(String texto, long dias) {
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) "
				+ "VALUES ('f', NULL, 'master', 'user', ?, ?)").params(texto, ha(dias, SEGUNDOS)).update();
	}

	@Test
	void ca21b_1_o_ciclo_apaga_as_mensagens_da_assistente_com_mais_de_90_dias() {
		mensagemDaAssistente("velha", 120);
		mensagemDaAssistente("noventa e um", 91);
		mensagemDaAssistente("recente", 89);
		mensagemDaAssistente("hoje", 0);
		expurgo.ciclo();
		assertThat(ids("SELECT texto FROM assistente_tecnica_mensagem ORDER BY id")).containsExactly("recente", "hoje");
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 2 mensagem(ns) da assistente técnica antigas apagadas (cliente 1)");
		assertSemExpurgoDeLixo();
	}

	@Test
	void ca21b_2_sem_mensagem_antiga_nada_e_apagado_e_nao_ha_info_da_assistente() {
		mensagemDaAssistente("recente", 89);
		expurgo.ciclo();
		assertThat(contar("assistente_tecnica_mensagem")).isEqualTo(1);
		assertThat(mensagensDoLog(Level.INFO)).noneMatch(m -> m.contains("assistente técnica"));
		org.mockito.Mockito.verify(assistente).expurgar();
	}

	@Test
	void ca21b_3_a_assistente_que_lanca_loga_o_error_e_nao_impede_o_dedupe_nem_os_logs() {
		evento("e8", 8);
		logAntigo("de 8 dias", 8);
		org.mockito.Mockito.doThrow(new IllegalStateException("x")).when(assistente).expurgar();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário da assistente técnica (cliente 1)");
		assertThat(ids("SELECT wa_msg_id FROM webhook_evento")).isEmpty();
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
	}

	@Test
	void ca18_10_no_atendimento_roda_o_dedupe_e_os_logs() {
		evento("e8", 8);
		evento("e6", 6);
		enviada("m31", 31);
		logAntigo("de 8 dias", 8);
		expurgo.ciclo();
		assertThat(ids("SELECT wa_msg_id FROM webhook_evento")).containsExactly("e6");
		assertThat(contar("mensagem_enviada")).isZero();
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 evento(s) do webhook e 1 envio(s) antigos apagados (cliente 1)");
		assertSemExpurgoDeLixo();
	}

	@Test
	void ca18_10_no_atendimento_as_reservas_da_central_nao_sao_tocadas() {
		lembreteDaCentral(1, 120);
		revisaoDaCentral("2024-01", 450);
		expurgo.ciclo();
		assertThat(contexto.getBeanNamesForType(RepositorioDaCentral.class)).as("a Central so existe no PESSOAL").isEmpty();
		assertThat(contar("central_lembrete")).isEqualTo(1);
		assertThat(contar("central_revisao")).isEqualTo(1);
		assertThat(mensagensDoLog(Level.INFO)).noneMatch(m -> m.contains("da Central"));
		assertSemExpurgoDeLixo();
	}

	@Test
	void ca18_10_no_atendimento_a_parte_do_dedupe_que_lanca_nao_impede_os_logs() {
		logAntigo("de 8 dias", 8);
		org.mockito.Mockito.doThrow(new IllegalStateException("x")).when(bancoDoWebhook).expurgarDedupe();
		expurgo.ciclo();
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário (cliente 1)");
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
	}
}
