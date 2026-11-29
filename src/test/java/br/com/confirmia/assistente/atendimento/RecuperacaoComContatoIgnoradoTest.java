package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CAO3 (spec O, O3, item c): a recuperação na subida nunca recria "esperando a equipe" (nem agenda resposta) para um contato da lista "Não é cliente"
 * ({@code contato_ignorado}). O caso é a marca ter entrado na lista depois de o pedido ou a transferência já estarem a caminho. O controle é o mesmo
 * contato fora da lista, que a recuperação trata como sempre.
 */
@Timeout(240)
class RecuperacaoComContatoIgnoradoTest extends BaseDoAgendador {

	@Autowired
	private ContatosIgnorados ignorados;

	private int reiniciar() {
		estadoDoAgendador.zerar();
		jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		return agendador.recuperarInterrompidos();
	}

	private long respondidoSemEnvio(String acao, String pedidoId) {
		long c = conversaId(numA, CLI);
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, "
				+ "mensagens_json, motivo) VALUES (?, ?, 'real', ?, ?, ?, ?, ?, ?)")
				.params(pedidoId, c, ultima, agora(), agora(), acao, "responder".equals(acao) ? "[\"resposta perdida\"]" : null,
						"transferir".equals(acao) ? "cancelamento" : null)
				.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	private void semGrupoNemAviso() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
	}

	@Test
	void controle_fora_da_lista_a_transferencia_sem_envio_e_aplicada() {
		semGrupoNemAviso();
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio("transferir", "caiu-t");
		reiniciar();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
	}

	@Test
	void cao3_transferencia_sem_envio_de_contato_ignorado_nao_cria_espera_pela_equipe() {
		semGrupoNemAviso();
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio("transferir", "caiu-t");
		ignorados.incluir(numA, CLI_TEL, "Colega", "teste");
		reiniciar();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("ia");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(agendador.avisarRecuperadas()).isZero();
		assertThat(envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).toList()).as("a equipe não é avisada").isEmpty();
	}

	@Test
	void cao3_marca_enviando_do_pedido_de_contato_ignorado_nao_vira_transferencia() {
		semGrupoNemAviso();
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio("transferir", "caiu-t");
		jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'enviando'").update();
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		reiniciar();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("ia");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(agendador.avisarRecuperadas()).isZero();
	}

	@Test
	void cao3_marca_da_automatica_de_contato_ignorado_e_desmarcada_sem_transferir() {
		semGrupoNemAviso();
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:muitos_turnos' WHERE conversa_id = ?").param(c).update();
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		// a inclusão na lista já limpa o motivo; a marca volta como se a queda tivesse ocorrido depois
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:muitos_turnos' WHERE conversa_id = ?").param(c).update();
		reiniciar();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("ia");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(l.get("motivo_transferencia")).isNull();
	}

	@Test
	void cao3_resposta_sem_envio_de_contato_ignorado_nao_agenda_pedido_novo() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoSemEnvio("responder", "caiu-r");
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		reiniciar();
		assertThat(linhaDe(c).get("responder_em")).isNull();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}
}
