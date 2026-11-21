package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.webhook.TratadorDeMensagem;

/**
 * CA10.19 (garantia 8): no ATENDIMENTO o cérebro do PESSOAL não é o destino de nenhuma conversa, não existe bean da Central e
 * nenhum pedido sai para a Anthropic falsa pelo caminho do PESSOAL. (O PESSOAL com agente "central" está em
 * FerramentasHabilitadasTest.)
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class PerfisDoCerebroTest extends BaseDoCerebro {

	@Autowired
	private ApplicationContext contexto;

	private void assentarSemComando(Msg m) {
		postar(m);
		esperarAte(() -> eventosRegistrados(idPrincipal, m.id()) == 1, 15);
		dormir(500);
		esperarAte(() -> locks.quantos() == 0, 15);
	}

	@Test
	void ca10_19_no_atendimento_nao_existe_bean_da_central() {
		assertThat(atendimento()).isTrue();
		assertThat(contexto.getBeansOfType(CentralDoCerebro.class)).isEmpty();
	}

	@Test
	void ca10_19_no_atendimento_nao_ha_tratador_do_pessoal_nem_o_cerebro_com_llm_como_destino() {
		var tratadores = contexto.getBeansOfType(TratadorDeMensagem.class).values();
		assertThat(tratadores).noneMatch(t -> t.getClass().getSimpleName().contains("TratadorDoPessoal"));
		Object processador = contexto.getBean("processadorDoAtendimento");
		assertThat(processador.getClass().getName()).doesNotContain("RespostaComLlm").doesNotContain("agentes.");
	}

	@Test
	void ca10_19_mensagem_de_conversa_com_modulo_no_atendimento_nao_chama_a_anthropic() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'individual', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')").params(idPrincipal, CLIENTE).update();
		assentarSemComando(msg(CLIENTE).texto("oi, preciso de ajuda"));
		assertThat(claude.pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(contar("uso", "")).isZero();
		// Spec 12a (CA12.4, roteamento.py:579-608): o módulo atendimento grava a mensagem do cliente, sem laço do cérebro
		assertThat(contar("mensagem", "")).isEqualTo(1);
		assertThat(contar("mensagem", "papel = 'user' AND jid = ?", CLIENTE)).isEqualTo(1);
	}

	@Test
	void ca10_19_mesmo_uma_conversa_com_destino_agente_no_atendimento_nao_passa_pelo_laco_do_pessoal() {
		long agente = agenteTres(SONNET);
		conversa(idPrincipal, TERCEIRO, "individual", 1, "AGENTE", agente, 0, null);
		assentarSemComando(msg(TERCEIRO).texto("oi"));
		assertThat(claude.pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(contar("mensagem", "")).isZero();
	}

	@Test
	void ca10_19_audio_no_atendimento_e_transcrito_pelo_modulo_e_gravado_sem_chamar_a_anthropic() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'individual', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')").params(idPrincipal, HUMANO).update();
		evo.midia("audio".getBytes());
		assentarSemComando(msg(HUMANO).audio(5));
		// Spec 12a (CA12.5, roteamento.py:579-583): o áudio é baixado e transcrito pelo módulo e a mensagem é gravada
		assertThat(transcritor.pedidos()).hasSize(1);
		assertThat(contar("mensagem", "papel = 'user' AND jid = ?", HUMANO)).isEqualTo(1);
		assertThat(claude.pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca10_19_nenhuma_chamada_a_servico_do_pessoal_no_atendimento() {
		long s = servicoDoCerebro();
		conversa(idPrincipal, MEMBRO, "individual", 1, "SERVICO", s, 0, null);
		assentarSemComando(msg(MEMBRO).texto("oi"));
		assertThat(servico.pedidos()).isEmpty();
	}
}
