package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.AvisoAoContatoDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * CAG3.11 (spec AG3, DAG3.11): cancelar com "avisar o contato" grava o cancelamento e, depois, manda a mensagem padrão pela conversa (lock e {@code mensagem_enviada}), uma vez só (chave
 * {@code agenda-cancelado-<id>}), sem a observação; o envio que falha não desfaz o cancelamento; sem conversa não há aviso; sem {@code atendimento_envio} editar o pedido com
 * {@code avisar_contato} é 403. A Evolution é só a falsa no loopback.
 */
class CancelarComAvisoTest extends BaseDoCalendario {

	@Autowired
	AvisoAoContatoDaAgenda aviso;

	private long marcarDaConversa(long conversa, String observacao) {
		var r = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa
						+ "},\"observacao\":\"" + observacao + "\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("id").asLong();
	}

	private java.util.List<String> textosEnviados() {
		return evo.chamadas("sendtext").stream().map(p -> JSON.readTree(p.corpo()).get("text").asString()).toList();
	}

	@Test
	void cag3_11_cancelar_com_aviso_envia_a_mensagem_padrao_uma_vez_pela_conversa_sem_a_observacao() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		long id = marcarDaConversa(conversa, "alergia a dipirona");
		var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("aviso").asString()).isEqualTo("enviado");
		assertThat(corpo(r).get("compromisso").get("situacao").asString()).isEqualTo("cancelado");

		assertThat(textosEnviados()).containsExactly(
				"Olá, Ana Souza! Seu horário de Limpeza de pele (sexta, 16/10, às 10:00) foi cancelado. Se quiser marcar outro, é só responder aqui.");
		assertThat(textosEnviados().getFirst()).doesNotContain("dipirona");
		assertThat(comoSuperusuario("SELECT count(*) FROM mensagem_enviada WHERE numero_id = " + NUMERO + " AND conversa_id = " + conversa))
				.as("mensagem_enviada gravada").isEqualTo("1");
		assertThat(comoSuperusuario("SELECT estado FROM atendimento_envio_painel WHERE chave = 'agenda-cancelado-" + id + "'")).isEqualTo("enviado");
		assertThat(comoSuperusuario("SELECT login FROM atendimento_envio_painel WHERE chave = 'agenda-cancelado-" + id + "'"))
				.as("o usuário do painel é o autor").isEqualTo("rec.b");
		assertThat(comoSuperusuario("SELECT count(*) FROM mensagem WHERE conversa_id = " + conversa + " AND papel = 'atendente'")).isEqualTo("1");

		// repetir o pedido não envia de novo (o compromisso já está cancelado: 409) e a mesma chave pela porta devolve o desfecho de antes
		assertThat(status(post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}"))).isEqualTo(409);
		String denovo = ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(2),
				() -> aviso.avisar(conversa, textosEnviados().getFirst(), "agenda-cancelado-" + id, 291L)));
		assertThat(denovo).isEqualTo("enviado");
		assertThat(textosEnviados()).as("nenhuma mensagem nova").hasSize(1);
	}

	@Test
	void cag3_11_envio_que_falha_nao_desfaz_o_cancelamento_e_a_tela_recebe_o_desfecho() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		long id = marcarDaConversa(conversa, "");
		evo.falhar("sendtext", "400");
		var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("aviso").asString()).isEqualTo("falhou");
		assertThat(corpo(r).get("compromisso").get("situacao").asString()).isEqualTo("cancelado");
		assertThat(comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE id = " + id)).isEqualTo("cancelado");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + id)).as("o horário foi liberado").isEqualTo("0");
	}

	@Test
	void cag3_11_resposta_incerta_da_evolution_vira_aviso_incerto_e_o_cancelamento_vale() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		long id = marcarDaConversa(conversa, "");
		evo.falhar("sendtext", "500");
		var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("aviso").asString()).isEqualTo("incerto");
		assertThat(comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE id = " + id)).isEqualTo("cancelado");
	}

	@Test
	void cag3_11_resposta_2xx_sem_key_id_ou_com_key_vazio_e_aviso_incerto_nunca_enviado() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		for (String modo : new String[]{"sem_key_id", "key_vazio", "nao_json"}) {
			evo.zerar();
			evo.instancia(INSTANCIA, "open", "5500000000201@s.whatsapp.net");
			evo.falhar("sendtext", modo);
			long id = marcarDaConversa(conversa, "");
			var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
			assertThat(status(r)).as(modo + ": " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("aviso").asString()).as(modo).isEqualTo("incerto");
			assertThat(comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE id = " + id)).isEqualTo("cancelado");
			comoSuperusuarioExecutar("UPDATE agenda_compromisso SET situacao = 'cancelado' WHERE id = " + id);
		}
	}

	@Test
	void cag3_11_contato_cujo_nome_e_so_o_telefone_recebe_ola_sem_nome() {
		long conversa = conversa(JID_ANA, null);
		long id = marcarDaConversa(conversa, "");
		var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(corpo(r).get("aviso").asString()).isEqualTo("enviado");
		assertThat(textosEnviados())
				.containsExactly("Olá! Seu horário de Limpeza de pele (sexta, 16/10, às 10:00) foi cancelado. Se quiser marcar outro, é só responder aqui.");
	}

	@Test
	void cag3_11_sem_conversa_nao_ha_aviso_e_sem_marcar_a_caixa_nada_sai() {
		long semConversa = marcar("2026-10-16T10:00", "Bia Contato Novo").get("id").asLong();
		var r = post(recepcao, "/compromissos/" + semConversa + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(status(r)).isEqualTo(200);
		JsonNode corpo = corpo(r);
		assertThat(corpo.get("aviso").isNull()).isTrue();
		long conversa = conversa(JID_ANA, "Ana Souza");
		long comConversa = marcarDaConversa(conversa, "");
		var sem = post(recepcao, "/compromissos/" + comConversa + "/cancelar", "{\"avisar_contato\":false}");
		assertThat(corpo(sem).get("aviso").isNull()).isTrue();
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}

	@Test
	void cag3_11_sem_atendimento_envio_editar_o_pedido_com_avisar_contato_e_403_e_nada_e_cancelado() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		long id = marcarDaConversa(conversa, "");
		var r = post(semEnvio, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("atendimento_envio");
		assertThat(comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE id = " + id)).isEqualTo("marcado");
		// sem marcar a caixa, quem não envia cancela normalmente
		assertThat(status(post(semEnvio, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":false}"))).isEqualTo(200);
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}
}
