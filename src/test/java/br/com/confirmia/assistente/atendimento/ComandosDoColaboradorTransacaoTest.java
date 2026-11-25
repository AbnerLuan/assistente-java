package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec F1b, CAF1b.4 (D5): a resposta do comando e a conclusão dele são uma transação só. Com a segunda gravação (o {@code concluido_em})
 * falhando, a primeira (a resposta e o desfecho) não fica no banco. A falha é forçada por um gatilho do SQLite no
 * {@code UPDATE OF concluido_em}. Telefones sintéticos.
 */
@Timeout(300)
class ComandosDoColaboradorTransacaoTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	@Autowired
	ComandosDoColaborador comandos;

	@AfterEach
	void soltarOGatilho() {
		PostgresDeTeste.removerGatilho("f1b_quebra_concluir");
	}

	private long semearComandoAberto(String waMsgId, String criadoEm) {
		jdbc.sql("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) "
				+ "VALUES (?, ?, ?, ?, 'corporativo', 'texto', ?, ?)")
				.params(numA, waMsgId, B_JID, B_TEL, UUID.randomUUID().toString(), criadoEm).update();
		return jdbc.sql("SELECT id FROM atendimento_comando WHERE wa_msg_id = ?").param(waMsgId).query(Long.class).single();
	}

	private void quebrarAConclusao() {
		PostgresDeTeste.gatilho("f1b_quebra_concluir", "BEFORE UPDATE OF concluido_em", "atendimento_comando", null, "falha forçada da segunda gravação");
	}

	private Map<String, Object> linha(long id) {
		return jdbc.sql("SELECT resposta, desfecho, concluido_em FROM atendimento_comando WHERE id = ?").param(id).query().singleRow();
	}

	// CAF1b.4: a resposta gravada depois do envio
	@Test
	void caf1b_4_resposta_enviada_e_conclusao_saem_juntas_e_se_a_conclusao_falha_a_resposta_volta() {
		long id = semearComandoAberto("F1B-TX-1", "2026-01-01T10:00:00");
		quebrarAConclusao();
		assertThatThrownBy(() -> comandos.gravarRespostaEConcluir(id, "enviada", false)).hasMessageContaining("falha forçada");
		assertThat(linha(id).get("resposta")).isNull();
		assertThat(linha(id).get("concluido_em")).isNull();

		PostgresDeTeste.removerGatilho("f1b_quebra_concluir");
		comandos.gravarRespostaEConcluir(id, "enviada", false);
		assertThat(linha(id).get("resposta")).isEqualTo("enviada");
		assertThat(linha(id).get("concluido_em")).isNotNull();
	}

	// CAF1b.4: o comando sem textos (resposta "nenhuma")
	@Test
	void caf1b_4_comando_sem_texto_grava_nenhuma_e_conclui_numa_transacao_so() {
		long id = semearComandoAberto("F1B-TX-2", "2026-01-01T10:00:00");
		quebrarAConclusao();
		var comando = Map.<String, Object>of("id", id, "numero_id", numA, "jid", B_JID);
		assertThatThrownBy(() -> comandos.responder(comando, List.of())).hasMessageContaining("falha forçada");
		assertThat(linha(id).get("resposta")).isNull();
		assertThat(linha(id).get("concluido_em")).isNull();
	}

	// CAF1b.4: só grava se ninguém respondeu antes, e o concluir vale de qualquer jeito
	@Test
	void caf1b_4_so_se_vazia_nao_sobrescreve_a_resposta_que_ja_existe() {
		long id = semearComandoAberto("F1B-TX-3", "2026-01-01T10:00:00");
		jdbc.sql("UPDATE atendimento_comando SET resposta = 'enviada' WHERE id = ?").param(id).update();
		comandos.gravarRespostaEConcluir(id, "nenhuma", true);
		assertThat(linha(id).get("resposta")).isEqualTo("enviada");
		assertThat(linha(id).get("concluido_em")).isNotNull();
	}

	// CAF1b.4: a recuperação da subida de um comando antigo (sem resposta ao colaborador)
	@Test
	void caf1b_4_recuperar_comando_antigo_nao_deixa_o_desfecho_sozinho_se_a_conclusao_falha() {
		long id = semearComandoAberto("F1B-TX-4", "2020-01-01T10:00:00");
		quebrarAConclusao();
		assertThatThrownBy(() -> comandos.recuperarContando()).hasMessageContaining("falha forçada");
		var depois = linha(id);
		assertThat(depois.get("desfecho")).as("o desfecho 'interrompido' voltou junto").isNull();
		assertThat(depois.get("resposta")).isNull();
		assertThat(depois.get("concluido_em")).isNull();

		PostgresDeTeste.removerGatilho("f1b_quebra_concluir");
		assertThat(comandos.recuperarContando()).isEqualTo(1);
		var concluido = linha(id);
		assertThat(concluido.get("desfecho")).isEqualTo("interrompido");
		assertThat(concluido.get("resposta")).isEqualTo("nenhuma");
		assertThat(concluido.get("concluido_em")).isNotNull();
	}
}
