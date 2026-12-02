package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;

/**
 * CAG4.10: queda depois do commit da marcação e antes do envio. Pedido em aberto e pedido respondido sem envio: na subida a IA não é chamada de novo, o contato recebe a mensagem padrão do
 * efeito uma única vez (subir duas vezes não reenvia) e o envio passa pelo lock da conversa com a mensagem registrada.
 */
class RecuperacaoDaAgendaTest extends BaseDaAgendaNaIa {

	@Autowired
	ChaveDoPedido chaves;

	/** A conversa do contato com uma mensagem, o pedido dado e a marcação da IA que o pedido tinha gravado (com a chave do pedido). */
	private long pedidoComMarcacao(boolean respondido) {
		ligar("ia_primeiro");
		cliente("quero cortar");
		long conversa = convA();
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ? AND papel = 'user'").param(conversa).query(Long.class).single();
		semearPedido(conversa, UUID.randomUUID().toString(), "real", agora(), respondido ? agora() : null, null, null);
		long pedido = jdbc.sql("SELECT max(id) FROM atendimento_pedido").query(Long.class).single();
		jdbc.sql("UPDATE atendimento_pedido SET ultima_msg_cliente_id = ?, acao = ?, enviadas = 0 WHERE id = ?")
				.params(ultima, respondido ? "responder" : null, pedido).update();
		// o pedido já tinha consumido o agendamento da resposta (responder_em) quando o processo caiu
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(conversa).update();
		String chave = chaves.porId(pedido);
		var servico = 1L;
		operacoesDaAgenda.marcar(new PedidoDeMarcacao(1, servico, null,
				java.time.LocalDateTime.of(2026, 10, 19, 15, 0).atZone(java.time.ZoneId.of("America/Sao_Paulo")).toInstant(),
				null, null, new PedidoDeMarcacao.Contato(conversa, "Ana", null), Origem.IA, false, false, "", chave, Autor.ia()));
		return conversa;
	}

	@Test
	void cag4_10_pedido_em_aberto_nao_volta_a_ia_e_o_contato_recebe_a_mensagem_padrao_uma_vez() {
		long conversa = pedidoComMarcacao(false);
		int chamadasAntes = chamadas().size();

		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("Marcado: segunda, 19/10, às 15:00.");
		assertThat(mensagensDe(numA, CLI)).extracting(m -> m.get("papel")).contains("atendente");
		assertThat(estadoDe(numA, CLI)).as("a IA continua a conversa").isEqualTo("ia");
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_conversa WHERE conversa_id = ? AND responder_em IS NOT NULL").param(conversa).query(Long.class)
				.single()).as("não reagendado")
				.isZero();

		rodarAgendador();
		agendador.recuperarInterrompidos();
		assertThat(enviadasAo(CLI)).as("subir de novo não reenvia").hasSize(1);
		assertThat(chamadas()).as("a IA não foi chamada").hasSize(chamadasAntes);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_envio WHERE tipo = 'resposta_da_agenda' AND estado = 'enviada'").query(Long.class).single())
				.isEqualTo(1);
	}

	@Test
	void cag4_10_pedido_respondido_sem_envio_tambem_e_recuperado_sem_refazer() {
		pedidoComMarcacao(true);
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("Marcado: segunda, 19/10, às 15:00.");
		agendador.recuperarInterrompidos();
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(chamadas()).isEmpty();
	}

	@Test
	void pedido_sem_efeito_na_agenda_segue_o_caminho_de_hoje() {
		ligar("ia_primeiro");
		cliente("oi");
		long conversa = convA();
		semearPedido(conversa, UUID.randomUUID().toString(), "real", agora(), null, null, null);
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_envio").query(Long.class).single()).isZero();
	}
}
