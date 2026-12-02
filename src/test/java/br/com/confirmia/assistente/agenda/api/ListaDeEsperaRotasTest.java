package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG6.8 e CAG6.9 (DG6.8): as rotas da lista de espera do painel: ler (função {@code agenda}, ver), incluir por conversa ou por nome e telefone e tirar da lista (editar); a segunda entrada
 * da mesma conversa e serviço é 409, os campos inválidos são 422 junto do campo, a lista desligada é 409 e quem não tem a função recebe 403.
 */
class ListaDeEsperaRotasTest extends BaseDoCalendario {

	@BeforeEach
	void ligarALista() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE agenda SET lista_de_espera = true WHERE id = " + agendaId);
	}

	private String corpoPorConversa(long conversa) {
		return "{\"conversa_id\":" + conversa + ",\"servico_id\":" + limpeza + ",\"dias\":[\"qui\"],\"periodos\":[\"tarde\"]}";
	}

	@Test
	void cag6_8_incluir_listar_e_tirar_da_lista() {
		long ana = conversa(JID_ANA, "Ana");
		var vazia = get(soVer, "/espera");
		assertThat(status(vazia)).as(texto(vazia)).isEqualTo(200);
		assertThat(corpo(vazia).get("ligada").asBoolean()).isTrue();
		assertThat(corpo(vazia).get("recuperados").asInt()).isZero();
		assertThat(corpo(vazia).get("entradas")).isEmpty();

		var criada = post(recepcao, "/espera", corpoPorConversa(ana));
		assertThat(status(criada)).as(texto(criada)).isEqualTo(201);
		var e = corpo(criada);
		assertThat(e.get("conversa_id").asLong()).isEqualTo(ana);
		assertThat(e.get("contato").asString()).isEqualTo("Ana");
		assertThat(e.get("servico").asString()).isEqualTo("Limpeza de pele");
		assertThat(e.get("preferencia").asString()).isEqualTo("às quintas, à tarde");
		assertThat(e.get("situacao").asString()).isEqualTo("ativa");
		assertThat(e.get("origem").asString()).isEqualTo("painel");
		assertThat(e.get("valido_ate").asString()).isEqualTo("2026-11-14");

		var lista = corpo(get(soVer, "/espera"));
		assertThat(lista.get("entradas")).hasSize(1);
		assertThat(lista.get("entradas").get(0).get("id").asLong()).isEqualTo(e.get("id").asLong());

		assertThat(status(post(recepcao, "/espera", corpoPorConversa(ana)))).as("a segunda entrada da mesma conversa e serviço").isEqualTo(409);
		assertThat(corpo(post(recepcao, "/espera", corpoPorConversa(ana))).get("codigo").asString()).isEqualTo("ja_na_lista");

		long id = e.get("id").asLong();
		assertThat(status(pedirFora("DELETE", B + "/espera/" + id, recepcao, null))).isEqualTo(204);
		assertThat(corpo(get(soVer, "/espera")).get("entradas")).isEmpty();
		assertThat(status(pedirFora("DELETE", B + "/espera/" + id, recepcao, null))).as("já encerrada").isEqualTo(404);
		assertThat(status(pedirFora("DELETE", B + "/espera/999999", recepcao, null))).isEqualTo(404);
	}

	@Test
	void cag6_8_por_nome_e_telefone_acha_ou_abre_a_conversa() {
		conversa(JID_ANA, "Ana");
		var existente = post(recepcao, "/espera", "{\"nome\":\"Ana\",\"telefone\":\"5542999990001\",\"servico_id\":" + limpeza + "}");
		assertThat(status(existente)).as(texto(existente)).isEqualTo(201);
		assertThat(corpo(existente).get("preferencia").asString()).as("sem preferência: qualquer horário").isEmpty();
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM conversa WHERE tenant_id = 2"))).as("achou a que já existia").isEqualTo(1);

		var nova = post(recepcao, "/espera", "{\"nome\":\"Bia\",\"telefone\":\"(42) 99999-0002\",\"servico_id\":" + limpeza + ",\"dias\":[\"seg\",\"sex\"]}");
		assertThat(status(nova)).as(texto(nova)).isEqualTo(201);
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM conversa WHERE tenant_id = 2"))).as("abriu a conversa da Bia").isEqualTo(2);
		assertThat(corpo(nova).get("contato").asString()).isEqualTo("Bia");
	}

	@Test
	void cag6_8_telefone_invalido_aponta_o_campo_telefone_do_corpo() {
		var r = post(recepcao, "/espera", "{\"nome\":\"Ana\",\"telefone\":\"123\",\"servico_id\":" + limpeza + "}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("loc").toString()).as("o campo da tela, não o de um contato aninhado")
				.isEqualTo("[\"body\",\"telefone\"]");
	}

	@Test
	void cag6_8_campos_invalidos_sao_422_junto_do_campo() {
		long ana = conversa(JID_ANA, "Ana");
		var semServico = post(recepcao, "/espera", "{\"conversa_id\":" + ana + "}");
		assertThat(status(semServico)).isEqualTo(422);
		assertThat(corpo(semServico).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"servico_id\"]");

		var diaRuim = post(recepcao, "/espera", "{\"conversa_id\":" + ana + ",\"servico_id\":" + limpeza + ",\"dias\":[\"domingao\"]}");
		assertThat(status(diaRuim)).isEqualTo(422);
		assertThat(corpo(diaRuim).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"dias\",0]");

		var extra = post(recepcao, "/espera", "{\"conversa_id\":" + ana + ",\"servico_id\":" + limpeza + ",\"x\":1}");
		assertThat(status(extra)).isEqualTo(422);

		var semContato = post(recepcao, "/espera", "{\"servico_id\":" + limpeza + "}");
		assertThat(status(semContato)).isEqualTo(422);

		var servicoDeFora = post(recepcao, "/espera", "{\"conversa_id\":" + ana + ",\"servico_id\":9999999}");
		assertThat(status(servicoDeFora)).isEqualTo(422);
		assertThat(corpo(servicoDeFora).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"servico_id\"]");

		var conversaDeFora = post(recepcao, "/espera", "{\"conversa_id\":9999999,\"servico_id\":" + limpeza + "}");
		assertThat(status(conversaDeFora)).isEqualTo(422);
		assertThat(corpo(conversaDeFora).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"conversa_id\"]");
		assertThat(corpo(get(soVer, "/espera")).get("entradas")).as("nada foi gravado").isEmpty();
	}

	@Test
	void cag6_8_com_a_lista_desligada_incluir_e_409_e_a_tela_mostra_desligada() {
		long ana = conversa(JID_ANA, "Ana");
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE agenda SET lista_de_espera = false WHERE id = " + agendaId);
		var r = post(recepcao, "/espera", corpoPorConversa(ana));
		assertThat(status(r)).isEqualTo(409);
		assertThat(corpo(r).get("codigo").asString()).isEqualTo("lista_de_espera_desligada");
		var tela = corpo(get(soVer, "/espera"));
		assertThat(tela.get("ligada").asBoolean()).isFalse();
		assertThat(tela.get("entradas")).isEmpty();
	}

	@Test
	void cag6_8_so_ver_nao_inclui_nem_tira_e_sem_a_funcao_e_403() {
		long ana = conversa(JID_ANA, "Ana");
		assertThat(status(post(soVer, "/espera", corpoPorConversa(ana)))).isEqualTo(403);
		assertThat(status(pedirFora("DELETE", B + "/espera/1", soVer, null))).isEqualTo(403);
		assertThat(status(get(semFuncao, "/espera"))).isEqualTo(403);
		assertThat(status(post(semFuncao, "/espera", corpoPorConversa(ana)))).isEqualTo(403);
		assertThat(status(pedirFora("DELETE", B + "/espera/1", semFuncao, null))).isEqualTo(403);
	}

	@Test
	void cag6_9_a_entrada_de_um_cliente_nao_aparece_para_outro() {
		long ana = conversa(JID_ANA, "Ana");
		assertThat(status(post(recepcao, "/espera", corpoPorConversa(ana)))).isEqualTo(201);
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_espera WHERE tenant_id = 2"))).isEqualTo(1);
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_espera WHERE tenant_id <> 2"))).isZero();
	}
}
