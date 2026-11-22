package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.central.RepositorioDaCentral;
import ch.qos.logback.classic.Level;

/**
 * Spec 18b, D7 (CA18.10) no ATENDIMENTO: o ciclo roda o dedupe do webhook e o expurgo do log_servidor, mas
 * {@code expurgarLembretes()}/{@code expurgarRevisoes()} (so PESSOAL) nao sao chamados, e a assistente tecnica (spec 17) nao entra.
 */
@Timeout(60)
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ExpurgoDiarioAtendimentoTest extends ExpurgoDiarioBase {

	@Autowired
	private ApplicationContext contexto;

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
		assertThat(mensagensDoLog(Level.INFO)).contains("Expurgo: 1 evento(s) do webhook e 1 envio(s) antigos apagados");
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
		assertThat(mensagensDoLog(Level.ERROR)).containsExactly("Falha no expurgo diário");
		assertThat(ids("SELECT mensagem FROM log_servidor WHERE mensagem LIKE 'de %'")).isEmpty();
	}
}
