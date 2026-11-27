package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Revisão do PR 57: a tentativa só sai se venceu há no máximo 24 h e nunca antes da ligação ou liberação (as vencidas há mais tempo são puladas, sem
 * envio), a palavra de saída marca o contato mesmo com o cliente suspenso, e a retomada só roda com o provedor nuvem.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(600)
class AntiBanEEscopoDaRetomadaTest extends BaseDaRetomada {

	@MockitoSpyBean
	EscolhaDoProvedor escolha;

	@AfterEach
	void restaurar() {
		Mockito.reset(escolha);
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = 'ativo' WHERE id = 1");
	}

	// ---------------- 1: nada de tentativas vencidas comprimidas ----------------

	@Test
	void ligar_com_conversas_de_10_e_29_dias_nao_envia_nada_fora_do_calendario_e_registra_as_puladas() {
		retomavel(numA, jidN(30), SEGUNDA_1830.minusDays(10));
		retomavel(numA, jidN(31), SEGUNDA_1830.minusDays(29));
		var saidas = andarPor(grade(SEGUNDA_1830, SEGUNDA_1830.plusDays(3), Duration.ofHours(1)));
		assertThat(saidas).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(reservas("pulada")).as("as 3 tentativas de cada conversa, puladas").isEqualTo(6);
		assertThat(reservas("enviada") + reservas("enviando") + reservas("incerta")).isZero();
	}

	@Test
	void tentativa_vencida_antes_da_ligacao_e_pulada_e_a_proxima_segue_o_calendario() {
		// a IA falou domingo 12:30; a 1ª venceu segunda 12:30 (6 h atrás, dentro das 24 h) mas a retomada só foi ligada segunda 18:00
		retomavel(numA, CLI, SEGUNDA_1830.minusHours(30));
		jdbc.sql("UPDATE retomada_config SET ligada_em = ? WHERE numero_id = ?").params(F.format(SEGUNDA_1830.minusMinutes(30)), numA).update();
		var saidas = andarPor(grade(SEGUNDA_1830, SEGUNDA_1830.plusDays(3), Duration.ofMinutes(30)));
		assertThat(saidas).as("só a 2ª, no calendário dela (3 dias depois da IA)").hasSize(1);
		assertThat(reservas("pulada")).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Passando para saber se ficou alguma dúvida 🙂");
	}

	@Test
	void depois_de_uma_pausa_longa_o_que_venceu_na_pausa_e_pulado_e_nao_sai_tudo_de_uma_vez() {
		// pausada há 5 dias; a 1ª tentativa venceu há 6 h (durante a pausa, antes da liberação)
		retomavel(numA, CLI, SEGUNDA_1830.minusHours(30));
		jdbc.sql("UPDATE retomada_config SET pausada_por = 'falhas', falhas_seguidas = 0, pausada_em = ? WHERE numero_id = ?")
				.params(F.format(SEGUNDA_1830.minusDays(5)), numA).update();
		assertThat(laco.voltar()).as("a volta de liberação não envia").isZero();
		assertThat(doBanco("SELECT pausada_por IS NULL FROM retomada_config WHERE numero_id = " + numA)).isEqualTo("t");
		relogio.definir(SEGUNDA_1830.plusMinutes(2));
		assertThat(laco.voltar()).as("a vencida durante a pausa não sai").isZero();
		assertThat(reservas("pulada")).isEqualTo(1);
		assertThat(envios()).isEmpty();
	}

	// ---------------- 2: "pare" com o cliente suspenso ----------------

	@Test
	void com_o_cliente_suspenso_a_palavra_de_saida_marca_o_contato_e_nada_e_respondido() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "oi", F.format(SEGUNDA_1830.minusDays(1)));
		semearMensagem(c, "assistant", "Olá!", F.format(SEGUNDA_1830.minusDays(1).plusMinutes(1)));
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = 'suspenso' WHERE id = 1");
		postar("atend-a", msg(CLI).texto("PARE!"));
		aquietarAtendimento();
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = 'ativo' WHERE id = 1");
		assertThat(contar("contato_sem_retomada", "origem = 'palavra'")).isEqualTo(1);
		assertThat(envios()).as("nada respondido").isEmpty();
	}

	// ---------------- 3: só com o provedor nuvem ----------------

	@Test
	void com_o_provedor_empresa_a_retomada_nao_roda() {
		retomavel(CLI);
		relogio.definir(LocalDateTime.of(2026, 10, 14, 12, 0));
		Mockito.doReturn(false).when(escolha).nuvemAtiva();
		assertThat(laco.voltar()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
	}
}
