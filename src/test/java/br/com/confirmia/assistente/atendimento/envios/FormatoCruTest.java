package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * CA16.22 (formato cru, D12): com o Clock e o Sorteio fixos, o corpo do Java sai byte a byte no formato do Python: JSON compacto, UTF-8 sem
 * escape, chaves na ordem da D12. NOTA: nesta fase nao ha a sonda do Python; o texto esperado foi montado pelas regras da D12 e por
 * {@code _saida}/{@code detalhe} do envio_massa.py (a paridade, CA16.23, fecha o byte a byte contra o Python de verdade).
 */
class FormatoCruTest extends BaseDoEnvioEmMassa {

	@Test
	void ca16_22_previa_com_cada_motivo_em_texto_cru() {
		Resp r = previa("numeros", List.of("abc", tel(1), tel(1), "123", "(01) 98765-4321", "+1 415 555 2671", "441234567890"));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"validos\":[\"" + tel(1) + "\"],\"invalidos\":[{\"valor\":\"abc\",\"motivo\":\"sem_digitos\"},"
				+ "{\"valor\":\"123\",\"motivo\":\"tamanho_invalido\"},{\"valor\":\"(01) 98765-4321\",\"motivo\":\"ddd_invalido\"},"
				+ "{\"valor\":\"+1 415 555 2671\",\"motivo\":\"numero_invalido\"},{\"valor\":\"441234567890\",\"motivo\":\"fora_do_brasil\"}],"
				+ "\"duplicados\":[\"" + tel(1) + "\"],\"do_bot\":[],\"duracao_estimada_s\":115}");
	}

	@Test
	void ca16_22_duracao_estimada_com_arredondamento_bancario_35_5_e_36_5_em_texto_cru() {
		assertThat(previa("intervalo_min_s", 30, "intervalo_max_s", 41).corpo()).endsWith("\"duracao_estimada_s\":36}");
		assertThat(previa("intervalo_min_s", 30, "intervalo_max_s", 43).corpo()).endsWith("\"duracao_estimada_s\":36}");
		assertThat(previa("intervalo_min_s", 30, "intervalo_max_s", 45).corpo()).endsWith("\"duracao_estimada_s\":38}");
	}

	@Test
	void ca16_22_detalhe_recem_criado_e_o_nome_com_acento_em_utf8_sem_escape() {
		Resp r = criar("nome", "Zé Ñandu");
		assertThat(r.status()).isEqualTo(201);
		assertThat(r.corpo()).isEqualTo("{\"id\":1,\"numero_id\":" + numA + ",\"numero_apelido\":\"João - Vendas\",\"nome\":\"Zé Ñandu\","
				+ "\"estado\":\"em_andamento\",\"pausa_motivo\":null,\"proximo_envio_em\":\"2026-10-12T10:00:00\",\"intervalo_min_s\":30,"
				+ "\"intervalo_max_s\":200,\"janela_inicio\":\"08:00\",\"janela_fim\":\"20:00\",\"falhas_seguidas\":0,\"login\":\"master\","
				+ "\"criado_em\":\"2026-10-12T10:00:00\",\"encerrado_em\":null,\"total\":3,\"contagens\":{\"pendente\":3},"
				+ "\"texto\":\"Olá! Promoção MARCA26TEXTO só hoje.\",\"itens\":[{\"ordem\":0,\"telefone\":\"" + tel(1)
				+ "\",\"estado\":\"pendente\",\"motivo\":null,\"tentativas\":0,\"conversa_id\":null,\"enviado_em\":null}],\"proxima_pagina\":0}");
	}

	@Test
	void ca16_22_detalhe_com_itens_em_todos_os_estados_e_lista_com_contagens_de_varios_estados() {
		long id = novoLote("nome", "Zé Ñandu", "numeros", tels(1, 7));
		String[] estados = { "enviado", "falhou", "incerto", "pulado", "cancelado", "enviando", "pendente" };
		String[] motivos = { null, "recusado", null, "sem_whatsapp", "cancelado", null, null };
		for (int i = 0; i < estados.length; i++) {
			jdbc.sql("UPDATE atendimento_envio_item SET estado = ?, motivo = ?, tentativas = ?, enviado_em = ? WHERE lote_id = ? AND ordem = ?")
				.params(estados[i], motivos[i], i == 0 ? 1 : 0, i == 0 || i == 2 ? "2026-10-12T10:00:00" : null, id, i).update();
		}
		Resp d = get(URL + "/" + id + "?limite=50");
		assertThat(d.corpo()).contains("\"contagens\":{\"cancelado\":1,\"enviado\":1,\"enviando\":1,\"falhou\":1,\"incerto\":1,\"pendente\":1,\"pulado\":1}")
			.contains("\"itens\":[{\"ordem\":0,\"telefone\":\"" + tel(1) + "\",\"estado\":\"enviado\",\"motivo\":null,\"tentativas\":1,"
					+ "\"conversa_id\":null,\"enviado_em\":\"2026-10-12T10:00:00\"},{\"ordem\":1,\"telefone\":\"" + tel(2)
					+ "\",\"estado\":\"falhou\",\"motivo\":\"recusado\",\"tentativas\":0,\"conversa_id\":null,\"enviado_em\":null}")
			.endsWith("\"proxima_pagina\":null}");
		Resp lista = get(URL);
		assertThat(lista.corpo()).startsWith("[{\"id\":" + id + ",\"numero_id\":" + numA).doesNotContain("\"texto\"").endsWith("}}]");
		assertThat(lista.corpo()).contains("\"total\":7,\"contagens\":{\"cancelado\":1,\"enviado\":1,\"enviando\":1,\"falhou\":1,\"incerto\":1,\"pendente\":1,\"pulado\":1}}");
	}

	@Test
	void ca16_22_erros_no_formato_detail_so_com_o_codigo() {
		assertThat(criar("aceite", false).corpo()).isEqualTo("{\"detail\":\"aceite_obrigatorio\"}");
		assertThat(get(URL + "/999").corpo()).isEqualTo("{\"detail\":\"lote_nao_encontrado\"}");
		assertThat(acao(999, "pausar").corpo()).isEqualTo("{\"detail\":\"lote_nao_encontrado\"}");
		long id = novoLote();
		assertThat(acao(id, "retomar").corpo()).isEqualTo("{\"detail\":\"transicao_invalida\"}");
		assertThat(criar().corpo()).isEqualTo("{\"detail\":\"lote_ativo_no_numero\"}");
	}

	@Test
	void ca16_22_422_do_pydantic_so_com_loc_msg_e_type_sem_input() {
		Resp r = post(URL, json(Map.of("chave", "x")));
		assertThat(r.status()).isEqualTo(422);
		r.json().path("detail").forEach(e -> assertThat(chaves(e)).containsExactlyInAnyOrder("type", "loc", "msg"));
	}
}
