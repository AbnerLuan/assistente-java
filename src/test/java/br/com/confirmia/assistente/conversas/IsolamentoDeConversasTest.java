package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * CA06.16 (garantia 3): num banco com as conversas A e B no mesmo número e A' com o mesmo jid de A em outro número,
 * nenhuma rota de A devolve mensagem, fato, perfil, resumo ou custo de B ou de A' (prova pelo texto do corpo); apagar fato
 * de B pela rota de A dá 404; as escritas de A não tocam B nem A'; o cadastro de A no número 2 cria outra conversa. Nenhuma
 * query filtra só por {@code jid}. Portado de test_spec29_conversas_atendimento.py (test_ca29_6) e test_api.py (isolados).
 */
class IsolamentoDeConversasTest extends BaseDeConversas {

	private long n2;
	private long a;
	private long b;
	private long a2;
	private long fatoB;
	private long fatoA2;

	@BeforeEach
	void semear() {
		n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		a = novaConversa(n1, JID_A, 1);
		b = novaConversa(n1, JID_B, 1);
		a2 = novaConversa(n2, JID_A, 1); // mesmo jid de A em outro número
		fato(a, "fato de A", "manual");
		fatoB = fato(b, "fato de B", "manual");
		fatoA2 = fato(a2, "fato de A linha", "manual");
		perfilDe(b, "perfil de B");
		perfilDe(a2, "perfil de A linha");
		sql("UPDATE conversa SET resumo = 'resumo de B', resumo_atualizado_em = '2026-10-01T08:00:00' WHERE id = ?", b);
		sql("UPDATE conversa SET resumo = 'resumo de A linha', resumo_atualizado_em = '2026-10-01T08:00:00' WHERE id = ?", a2);
		mensagem(a, "user", "mensagem de A");
		mensagem(b, "user", "mensagem de B");
		mensagem(a2, "user", "mensagem de A linha");
		uso(JID_A, a, null, "m", 0.125, hoje() + "T09:00:00");
		uso(JID_B, b, null, "m", 9.75, hoje() + "T09:00:00");
		uso(JID_A, a2, null, "m", 7.25, hoje() + "T09:00:00");
	}

	@Test
	void ca06_16_nenhuma_rota_de_leitura_de_a_devolve_dado_de_b_ou_da_linha_do_mesmo_jid_em_outro_numero() {
		String base = url(a);
		var corpo = new StringBuilder();
		for (String sufixo : new String[] { "", "/fatos", "/perfil", "/resumo", "/mensagens", "/custos" }) {
			corpo.append(texto(leitura(base + sufixo)));
		}
		String tudo = corpo.toString();
		assertThat(tudo).contains("fato de A").contains("mensagem de A");
		assertThat(tudo).doesNotContain("de B").doesNotContain("de A linha").doesNotContain("9.75").doesNotContain("7.25");
		assertThat(tudo).doesNotContain("\"custo_hoje\":0.125,\"custo_mes\":9.75");
		// port: test_ca29_6_isolamento_por_conversa
	}

	@Test
	void ca06_16_as_mesmas_rotas_de_a_linha_so_trazem_o_que_e_dela() {
		String base = url(a2);
		var corpo = new StringBuilder();
		for (String sufixo : new String[] { "", "/fatos", "/perfil", "/resumo", "/mensagens", "/custos" }) {
			corpo.append(texto(leitura(base + sufixo)));
		}
		assertThat(corpo.toString()).contains("fato de A linha").contains("perfil de A linha").contains("resumo de A linha")
			.contains("mensagem de A linha").contains("7.25");
		assertThat(corpo.toString()).doesNotContain("fato de A\"").doesNotContain("mensagem de A\"")
			.doesNotContain("0.125").doesNotContain("de B");
	}

	@Test
	void ca06_16_os_totais_de_custo_da_conversa_a_nao_somam_o_uso_de_b_nem_da_linha() {
		var c = ok(leitura(url(a, "/custos")));
		assertThat(c.get("total").asDouble()).isEqualTo(0.125);
		assertThat(c.get("hoje").asDouble()).isEqualTo(0.125);
		var d = ok(leitura(url(a)));
		assertThat(d.get("custo_hoje").asDouble()).isEqualTo(0.125);
		assertThat(d.get("custo_mes").asDouble()).isEqualTo(0.125);
	}

	@Test
	void ca06_16_apagar_fato_de_b_ou_da_linha_pela_rota_de_a_da_404_e_os_fatos_continuam() {
		espera(apagar(url(a, "/fatos/" + fatoB), tokenDoDono()), 404, "Fato não encontrado nesta conversa");
		espera(apagar(url(a, "/fatos/" + fatoA2), tokenDoDono()), 404, "Fato não encontrado nesta conversa");
		assertThat(contar("SELECT count(*) FROM fato")).isEqualTo(3);
		assertThat(contar("SELECT count(*) FROM fato WHERE id IN (" + fatoB + ", " + fatoA2 + ")")).isEqualTo(2);
	}

	@Test
	void ca06_16_as_escritas_de_a_nao_tocam_b_nem_a_linha() {
		var antesB = conversaNoBanco(b);
		var antesA2 = conversaNoBanco(a2);
		assertThat(status(put(url(a, "/perfil"), tokenDoDono(), Map.of("conteudo_md", "novo perfil de A")))).isEqualTo(200);
		assertThat(status(put(url(a, "/resumo"), tokenDoDono(), Map.of("resumo", "novo resumo de A")))).isEqualTo(200);
		assertThat(status(post(url(a, "/fatos"), tokenDoDono(), Map.of("texto", "outro fato de A")))).isEqualTo(201);
		assertThat(status(semCorpo("POST", url(a, "/limpar"), tokenDoDono()))).isEqualTo(200);
		assertThat(status(put(url(a), tokenDoDono(), mapa("apelido", "A mudou", "limite_diario_usd", 5)))).isEqualTo(200);
		assertThat(status(put(url(a, "/destino"), tokenDoDono(), corpoDeDestino()))).isEqualTo(200);
		assertThat(status(apagar(url(a, "/resumo"), tokenDoDono()))).isEqualTo(204);
		assertThat(conversaNoBanco(b)).isEqualTo(antesB);
		assertThat(conversaNoBanco(a2)).isEqualTo(antesA2);
		assertThat(linhaDe("SELECT conteudo_md FROM perfil WHERE conversa_id = ?", b)).containsEntry("conteudo_md", "perfil de B");
		assertThat(linhaDe("SELECT conteudo_md FROM perfil WHERE conversa_id = ?", a2)).containsEntry("conteudo_md",
				"perfil de A linha");
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + b)).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + a2)).isEqualTo(1);
	}

	@Test
	void ca06_16_apagar_a_nao_leva_a_memoria_de_b_nem_da_linha() {
		assertThat(status(apagar(url(a), tokenDoDono()))).isEqualTo(204);
		assertThat(contar("SELECT count(*) FROM mensagem WHERE conversa_id IN (" + b + ", " + a2 + ")")).isEqualTo(2);
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id IN (" + b + ", " + a2 + ")")).isEqualTo(2);
		assertThat(contar("SELECT count(*) FROM perfil WHERE conversa_id IN (" + b + ", " + a2 + ")")).isEqualTo(2);
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + a)).isZero();
	}

	@Test
	void ca06_16_a_escrita_na_linha_de_outro_numero_nao_mexe_em_a() {
		var antesA = conversaNoBanco(a);
		assertThat(status(put(url(a2, "/perfil"), tokenDoDono(), Map.of("conteudo_md", "só da linha")))).isEqualTo(200);
		assertThat(status(post(url(a2, "/fatos"), tokenDoDono(), Map.of("texto", "fato novo da linha")))).isEqualTo(201);
		assertThat(status(put(url(a2), tokenDoDono(), mapa("apelido", "Linha")))).isEqualTo(200);
		assertThat(status(semCorpo("POST", url(a2, "/limpar"), tokenDoDono()))).isEqualTo(200);
		assertThat(conversaNoBanco(a2)).containsEntry("apelido", "Linha");
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + a2)).isEqualTo(2);
		assertThat(conversaNoBanco(a)).isEqualTo(antesA);
		assertThat(contar("SELECT count(*) FROM perfil WHERE conversa_id = " + a)).isZero();
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + a)).isEqualTo(1);
	}

	@Test
	void ca06_16_o_cadastro_de_a_no_numero_2_cria_outra_conversa_sem_tocar_na_do_numero_1() {
		sql("DELETE FROM conversa WHERE id = ?", a2);
		var antes = conversaNoBanco(a);
		var corpo = corpoDeConversa(JID_A);
		corpo.put("numero_id", n2);
		corpo.put("apelido", "No número 2");
		var r = post("/api/conversas", tokenDoDono(), corpo);
		var c = ok(r, 201);
		assertThat(c.get("id").asLong()).isNotEqualTo(a);
		assertThat(c.get("numero_id").asLong()).isEqualTo(n2);
		assertThat(conversaNoBanco(a)).isEqualTo(antes);
		assertThat(contar("SELECT count(*) FROM conversa WHERE jid = '" + JID_A + "'")).isEqualTo(2);
		// a conversa nova nasce sem a memória da outra
		assertThat(ok(leitura(url(c.get("id").asLong(), "/mensagens"))).get("mensagens").size()).isZero();
		assertThat(ok(leitura(url(c.get("id").asLong(), "/fatos"))).size()).isZero();
		assertThat(ok(leitura(url(c.get("id").asLong(), "/custos"))).get("total").asDouble() == 0.0).isTrue();
	}

	@Test
	void ca06_16_a_lista_com_numero_id_separa_as_conversas_do_mesmo_jid() {
		var doN1 = ok(leitura("/api/conversas?numero_id=" + n1));
		var doN2 = ok(leitura("/api/conversas?numero_id=" + n2));
		assertThat(idsDe(doN1)).containsExactlyInAnyOrder(a, b);
		assertThat(idsDe(doN2)).containsExactly(a2);
	}
}
