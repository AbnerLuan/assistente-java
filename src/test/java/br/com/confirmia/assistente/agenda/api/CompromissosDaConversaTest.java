package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG3.5 (spec AG3, DAG3.14): o cartão "Horários" da conversa A mostra só os compromissos futuros não cancelados de A (nunca os de B, mesmo com o mesmo nome e telefone), até 5, o mais cedo
 * primeiro; a conversa de um número que não aponta para a agenda, e a de outro cliente, são 404.
 */
class CompromissosDaConversaTest extends BaseDoCalendario {

	private String corpoDaConversa(long conversaId, String inicio) {
		return "{\"servico_id\":" + limpeza + ",\"inicio\":\"" + inicio + "\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversaId
				+ ",\"nome\":\"Ana Souza\"},\"observacao\":\"\",\"encaixe\":false}";
	}

	private long marcarDaConversa(long conversaId, String inicio) {
		var r = post(recepcao, "/compromissos", corpoDaConversa(conversaId, inicio));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("id").asLong();
	}

	@Test
	void cag3_5_so_os_futuros_nao_cancelados_da_propria_conversa_mesmo_com_o_mesmo_nome_e_telefone() {
		long a = conversa(JID_ANA, "Ana Souza");
		// outra conversa com o mesmo nome (e o mesmo telefone gravado no compromisso do contato novo)
		long b = conversa(JID_ANA2, "Ana Souza");
		long daA1 = marcarDaConversa(a, "2026-10-16T10:00");
		long daA2 = marcarDaConversa(a, "2026-10-19T10:00");
		long cancelado = marcarDaConversa(a, "2026-10-20T10:00");
		marcarDaConversa(b, "2026-10-16T14:00");
		var novoComTelefone = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza
						+ ",\"inicio\":\"2026-10-21T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana Souza\",\"telefone\":\"5542999990001\"},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(novoComTelefone)).as(texto(novoComTelefone)).isEqualTo(201);
		assertThat(status(post(recepcao, "/compromissos/" + cancelado + "/cancelar", "{\"avisar_contato\":false}"))).isEqualTo(200);

		var lista = corpo(get(soVer, "/compromissos?conversa_id=" + a));
		assertThat(lista).hasSize(2);
		assertThat(lista.get(0).get("id").asLong()).isEqualTo(daA1);
		assertThat(lista.get(1).get("id").asLong()).isEqualTo(daA2);
		assertThat(lista.get(0).get("contato").get("conversa_id").asLong()).isEqualTo(a);
		assertThat(corpo(get(soVer, "/compromissos?conversa_id=" + b))).hasSize(1);
	}

	@Test
	void cag3_5_o_que_ja_passou_nao_entra_e_a_lista_vai_ate_5_do_mais_cedo_para_o_mais_tarde() {
		long a = conversa(JID_ANA, "Ana Souza");
		var ids = new ArrayList<Long>();
		for (String dia : new String[]{"2026-10-16", "2026-10-19", "2026-10-20", "2026-10-21", "2026-10-22", "2026-10-23", "2026-10-26"}) {
			ids.add(marcarDaConversa(a, dia + "T10:00"));
		}
		var lista = corpo(get(soVer, "/compromissos?conversa_id=" + a));
		assertThat(lista).hasSize(5);
		assertThat(lista.get(0).get("id").asLong()).isEqualTo(ids.get(0));
		assertThat(lista.get(4).get("id").asLong()).isEqualTo(ids.get(4));
		// passada a hora do primeiro, ele sai da lista
		irPara(java.time.LocalDateTime.of(2026, 10, 16, 10, 30));
		assertThat(corpo(get(soVer, "/compromissos?conversa_id=" + a)).get(0).get("id").asLong()).isEqualTo(ids.get(1));
	}

	@Test
	void cag3_5_conversa_de_numero_que_nao_aponta_para_a_agenda_ou_de_outro_cliente_e_404() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (202, 'atend-c2-202', 'Outro', '5500000000202', 'conectado', now())");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES (202, '5542999990009@s.whatsapp.net', 'Fora', 'individual', 'MODULO', NULL, 'atendimento', true, now())");
		long fora = Long.parseLong(comoSuperusuario("SELECT id FROM conversa WHERE tenant_id = 2 AND numero_id = 202"));
		assertThat(status(get(soVer, "/compromissos?conversa_id=" + fora))).as("número que não aponta para a agenda").isEqualTo(404);
		assertThat(status(get(soVer, "/compromissos?conversa_id=999999"))).as("conversa que não existe").isEqualTo(404);

		criarCliente(3, "Clinica Sintetica C", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(3,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (301, 'atend-c3-301', 'C', '5500000000301', 'conectado', now())",
				"INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES (301, '5542999990003@s.whatsapp.net', 'De C', 'individual', 'MODULO', NULL, 'atendimento', true, now())");
		long deC = Long.parseLong(comoSuperusuario("SELECT id FROM conversa WHERE tenant_id = 3"));
		assertThat(status(get(soVer, "/compromissos?conversa_id=" + deC))).as("conversa de outro cliente").isEqualTo(404);
	}
}
