package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * Achado da revisão de segurança do PR #64 (D12/D17): num número com nicho o motivo livre da IA nunca chega ao banco, ao evento nem ao aviso, também quando o
 * processo cai no meio da transferência e a recuperação na subida a aplica; os códigos conhecidos passam; sem nicho nada muda; a marca do pedido não guarda
 * o texto livre.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class MotivoNaRecuperacaoNoNichoTest extends BaseDoNicho {

	private static final String LIVRE = "gestante com dor no tratamento X";

	private void comNicho() {
		numeroComoNovo(numA);
		assertThat(status(aplicar(numA, "{\"nicho\":\"estetica\"}"))).isEqualTo(200);
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		config(numA, "modo", "ia_primeiro");
	}

	/** Um pedido real respondido com a transferência decidida e sem envio (a queda foi depois de decidir). */
	private long pedidoTransferirSemEnvio(String motivo) {
		cliente("oi, tenho uma dúvida");
		long c = convA();
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, motivo) "
				+ "VALUES ('caiu', ?, 'real', ?, ?, ?, 'transferir', ?)").params(c, ultima, agora(), agora(), motivo).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	private void subir() {
		estadoDoAgendador.zerar();
		jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		agendador.recuperarInterrompidos();
	}

	private String eventoDeTransferencia(long c) {
		return eventos(c).stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).findFirst().orElseThrow()
				.get("dados_json").toString();
	}

	@Test
	void numero_com_nicho_recuperacao_da_transferencia_com_motivo_livre_grava_o_rotulo_generico_no_banco_no_evento_e_no_aviso() {
		comNicho();
		ligar("ia_primeiro");
		long c = pedidoTransferirSemEnvio(LIVRE);
		subir();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("transferencia");
		assertThat(eventoDeTransferencia(c)).contains("transferencia").doesNotContain("gestante").doesNotContain("dor");
		assertThat(agendador.avisarRecuperadas()).isEqualTo(1);
		var aoGrupo = envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).toList();
		assertThat(aoGrupo).hasSize(1);
		assertThat(aoGrupo.getFirst().toString()).contains("Motivo: transferencia").doesNotContain("gestante");
	}

	@Test
	void numero_com_nicho_a_marca_enviando_do_pedido_com_motivo_livre_tambem_grava_o_rotulo_generico() {
		comNicho();
		ligar("ia_primeiro");
		long c = pedidoTransferirSemEnvio(LIVRE);
		jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'enviando'").update();
		subir();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("transferencia");
		assertThat(eventoDeTransferencia(c)).doesNotContain("gestante");
	}

	@Test
	void numero_com_nicho_recuperacao_com_codigo_conhecido_mantem_o_codigo_inclusive_o_de_marca_automatica() {
		comNicho();
		ligar("ia_primeiro");
		long c = pedidoTransferirSemEnvio("Pergunta de saúde");
		subir();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("pergunta_de_saude");
		assertThat(eventoDeTransferencia(c)).contains("pergunta_de_saude");
	}

	@Test
	void numero_com_nicho_marca_automatica_recuperada_mantem_o_codigo() {
		comNicho();
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:muitos_turnos' WHERE conversa_id = ?").param(c).update();
		subir();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("muitos_turnos");
	}

	@Test
	void numero_sem_nicho_a_recuperacao_nao_muda_nada_e_o_motivo_livre_fica() {
		config(numA, "modo", "ia_primeiro");
		ligar("ia_primeiro");
		long c = pedidoTransferirSemEnvio(LIVRE);
		subir();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo(LIVRE);
		assertThat(eventoDeTransferencia(c)).contains("gestante");
	}

	@Test
	void a_marca_do_pedido_nao_guarda_o_texto_livre_no_numero_com_nicho_e_guarda_sem_nicho() {
		comNicho();
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir(LIVRE, "Vou verificar e já te retorno."));
		cicloCom("estou grávida, posso fazer botox?");
		var pedido = jdbc.sql("SELECT motivo FROM atendimento_pedido ORDER BY id DESC LIMIT 1").query(String.class).single();
		assertThat(pedido).isEqualTo("transferencia");
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE motivo LIKE '%gestante%'").query(Long.class).single()).isZero();
	}

	@Test
	void a_marca_do_pedido_sem_nicho_guarda_o_motivo_como_veio() {
		config(numA, "modo", "ia_primeiro");
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir(LIVRE, "Vou verificar e já te retorno."));
		cicloCom("quero falar com alguém");
		var pedido = jdbc.sql("SELECT motivo FROM atendimento_pedido ORDER BY id DESC LIMIT 1").query(String.class).single();
		assertThat(pedido).isEqualTo(LIVRE);
	}
}
