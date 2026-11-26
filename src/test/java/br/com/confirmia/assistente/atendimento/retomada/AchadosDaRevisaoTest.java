package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.canal.Canais;

/** Achados do code-review da VR (PR 57): reserva ligada à mensagem, envio em massa nunca é perseguido, falha depois da reserva e pausa por falha. */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(600)
class AchadosDaRevisaoTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);
	private static final LocalDateTime QUINTA_17H = LocalDateTime.of(2026, 10, 15, 17, 0);

	@MockitoSpyBean
	Canais canais;
	@Autowired
	RepositorioDaRetomada repositorio;

	@Test
	void achado1_envio_sem_key_id_nao_vira_a_ultima_mensagem_da_clinica_nem_abre_outra_sequencia() {
		evo.sendTextDoDestino(CLI, "sem_key_id");
		retomavel(CLI);
		var saidas = andarPor(grade(QUARTA_12H, QUINTA_17H, Duration.ofMinutes(20)));
		assertThat(saidas).as("só a tentativa 1; a 2 vence na quinta 18:30").hasSize(1);
		assertThat(reservas()).isEqualTo(1);
		assertThat(contar("retomada_envio", "mensagem_id IS NOT NULL")).as("a reserva aponta para a mensagem").isEqualTo(1);
	}

	@Test
	void achado2_a_retomada_nunca_persegue_o_envio_em_massa() {
		// o contato escreveu e a IA respondeu na segunda 18:30; na terça 10:00 um envio em massa falou com ele: a sequência segue ancorada na IA
		long c = retomavel(CLI);
		semearMensagem(c, "atendente", "Promoção só hoje", F.format(LocalDateTime.of(2026, 10, 13, 10, 0)));
		marcarComoEnvioEmMassa(c, "Promoção só hoje");
		LocalDateTime esperado = esperado(SEGUNDA_1830.plusDays(1), sorteioDe(c, SEGUNDA_1830, 1), SEG_SAB, java.util.Set.of());
		var saidas = andarPor(grade(LocalDateTime.of(2026, 10, 13, 8, 0), LocalDateTime.of(2026, 10, 14, 12, 0), Duration.ofMinutes(20), esperado));
		assertThat(saidas).as("sai a partir da última mensagem que não é do envio em massa (a IA), não da de terça 10:00").containsExactly(esperado);
	}

	@Test
	void achado2_conversa_so_com_mensagem_de_envio_em_massa_nunca_e_retomada() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "oi", F.format(SEGUNDA_1830.minusMinutes(30)));
		semearMensagem(c, "atendente", "Promoção só hoje", F.format(SEGUNDA_1830));
		marcarComoEnvioEmMassa(c, "Promoção só hoje");
		var saidas = andarPor(grade(QUARTA_12H, QUARTA_12H.plusDays(10), Duration.ofHours(1)));
		assertThat(saidas).isEmpty();
		assertThat(reservas()).isZero();
	}

	@Test
	void achado3_excecao_depois_da_reserva_marca_incerta_conta_a_falha_e_agenda_o_proximo() {
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		Mockito.doThrow(new IllegalStateException("falha sintética depois da reserva")).when(canais).doNumero(Mockito.any());
		try {
			laco.voltar();
		}
		finally {
			Mockito.reset(canais);
		}
		assertThat(reservas("enviando")).as("nunca fica enviando").isZero();
		assertThat(reservas("incerta") + reservas("falhou")).isEqualTo(1);
		assertThat(doBanco("SELECT falhas_seguidas FROM retomada_config WHERE numero_id = " + numA)).isEqualTo("1");
		assertThat(doBanco("SELECT proximo_envio_em IS NOT NULL FROM retomada_config WHERE numero_id = " + numA)).isEqualTo("t");
	}

	@Test
	void achado5_a_pausa_por_falhas_se_mede_de_pausada_em_e_nao_do_atualizado_em_que_o_put_reinicia() {
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		jdbc.sql("UPDATE retomada_config SET pausada_por = 'falhas', falhas_seguidas = 3, pausada_em = ?, atualizado_em = ? WHERE numero_id = ?")
				.params(F.format(QUARTA_12H.minusMinutes(61)), F.format(QUARTA_12H), numA).update();
		laco.voltar();
		assertThat(doBanco("SELECT pausada_por IS NULL FROM retomada_config WHERE numero_id = " + numA)).as("libera depois de 1 h da pausa").isEqualTo("t");
	}

	private void marcarComoEnvioEmMassa(long conversaId, String texto) {
		long mensagemId = jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ? AND conteudo = ?").params(conversaId, texto).query(Long.class).single();
		long agora = jdbc.sql("SELECT count(*) FROM atendimento_envio_lote").query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, login, "
				+ "aceite_em, criado_em, atualizado_em) VALUES (?, ?, ?, 45, 180, '09:00', '19:00', 'concluido', 'dono', ?, ?, ?)")
				.params("lote-achado-" + agora, numA, texto, F.format(SEGUNDA_1830), F.format(SEGUNDA_1830), F.format(SEGUNDA_1830)).update();
		long lote = jdbc.sql("SELECT max(id) FROM atendimento_envio_lote").query(Long.class).single();
		jdbc.sql(
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, conversa_id, mensagem_id, estado, atualizado_em) VALUES (?, 1, '5500000000099', ?, ?, 'enviado', ?)")
				.params(lote, conversaId, mensagemId, F.format(SEGUNDA_1830)).update();
	}
}
