package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * CA11b.12 e CA11b.13 (D4, D9) sem CENTRAL_NUMERO: as rotinas nao rodam, nada e consultado nem enviado, o aviso de configuracao sai uma vez
 * por hora e a RotinaDaCentral nao e criada (ou, se existir, nao esta rodando) mesmo com as tarefas de fundo ligadas. Com
 * CENTRAL_NUMERO vazio o MEU_JID nao serve de reserva para as rotinas (as ferramentas continuam valendo na conversa do dono).
 */
@TestPropertySource(properties = "assistente.central.tarefas-de-fundo=true")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(180)
class RotinaSemNumeroTest extends BaseDaRotina {

	@DynamicPropertySource
	static void semConfig(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.numero", "  ");
	}

	// port: test_central_sem_configuracao_nao_faz_nada[CENTRAL_NUMERO], test_ca34_5_central_sem_configuracao_nao_consulta[CENTRAL_NUMERO], test_ciclo_de_vida_pessoal_sem_configuracao_nao_cria[CENTRAL_NUMERO]
	@Test
	void ca11b_13_sem_numero_as_rotinas_nao_rodam_e_a_rotina_nao_e_criada() {
		falsa.lembretes.add(item());
		falsa.pendentes.add(rev());
		assertThat(volta()).isZero();
		assertThat(voltaRev()).isZero();
		assertThat(central.pedidos()).isEmpty();
		assertThat(tentativas()).isZero();
		assertThat(reservas() + reservasRev()).isZero();
		assertThat(avisos("Lembretes da Central desligados: faltam CENTRAL_URL, CENTRAL_TOKEN ou CENTRAL_NUMERO")).isEqualTo(1);
		assertThat(rotina == null || !rotina.isRunning()).as("a rotina nao sobe sem as tres variaveis").isTrue();
	}

	// o MEU_JID e o dono das ferramentas (11a, D10) mas nao serve de reserva para as rotinas (D4): a conversa dele existe e nada sai
	@Test
	void ca11b_12_sem_central_numero_o_meu_jid_nao_serve_de_reserva_para_as_rotinas_mas_as_ferramentas_valem() throws Exception {
		assertThat(centralDoCerebro.conversaPermitida(convDoDono())).isTrue();
		assertThat(exec("central_resumo")).isNotBlank();
		central.zerar();
		falsa.lembretes.add(item());
		assertThat(volta()).isZero();
		assertThat(central.pedidos()).isEmpty();
		assertThat(tentativas()).isZero();
	}
}
