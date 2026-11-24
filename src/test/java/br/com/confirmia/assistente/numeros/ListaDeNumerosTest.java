package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;

/** CA02.2: GET /api/numeros (PESSOAL). */
class ListaDeNumerosTest extends NumerosComEvolution {

	@Test
	void ca02_2_ordena_por_principal_desc_e_id_e_traz_so_os_campos_de_numero_saida() {
		// o principal nasce primeiro (id 1); insiro um não principal com id menor trocando a ordem dos ids
		jdbc.sql("DELETE FROM numero").update();
		long c = semearNumero("c", "C", 0, 1, "desconhecido", null, null);
		long principal = semearNumero("teste", "Principal", 1, 1, "conectado", "2026-10-12T09:00:00", "5500000000001");
		long b = semearNumero("b", "B", 0, 0, "desconectado", "2026-10-12T08:00:00", null);
		jdbc.sql("UPDATE numero SET bot_lid = '123@lid', destino_padrao_tipo = 'AGENTE', destino_padrao_id = 7 "
				+ "WHERE id = ?").param(b).update();

		var r = get("/api/numeros");
		assertThat(status(r)).isEqualTo(200);
		var lista = corpo(r);
		var ids = new ArrayList<Long>();
		lista.forEach(n -> ids.add(n.get("id").asLong()));
		assertThat(ids).containsExactly(principal, c, b);
		for (var n : lista) {
			assertThat(n.propertyNames()).containsExactlyInAnyOrderElementsOf(CHAVES_DO_NUMERO);
			assertThat(n.has("bot_lid")).isFalse();
			assertThat(n.has("webhook_sincronizado")).isFalse();
			assertThat(n.get("motivo").isNull()).isTrue();
			assertThat(n.get("proxima_tentativa").isNull()).isTrue();
			assertThat(n.get("aviso").isNull()).isTrue();
		}
		var p = lista.get(0);
		assertThat(p.get("principal").isBoolean()).isTrue();
		assertThat(p.get("principal").asBoolean()).isTrue();
		assertThat(p.get("ativo").asBoolean()).isTrue();
		assertThat(p.get("status").asString()).isEqualTo("conectado");
		assertThat(p.get("status_em").asString()).isEqualTo("2026-10-12T09:00:00");
		assertThat(p.get("telefone").asString()).isEqualTo("5500000000001");
		assertThat(p.get("destino_padrao").isNull()).isTrue();
		var inativo = lista.get(2);
		assertThat(inativo.get("ativo").isBoolean()).isTrue();
		assertThat(inativo.get("ativo").asBoolean()).isFalse();
		assertThat(inativo.get("destino_padrao").get("tipo").asString()).isEqualTo("AGENTE");
		assertThat(inativo.get("destino_padrao").get("id").asLong()).isEqualTo(7);
		assertThat(inativo.get("destino_padrao").get("modulo").isNull()).isTrue();
		assertThat(texto(r)).doesNotContain("123@lid");
		// port: test_get_numeros_lista_sem_segredo
	}

	@Test
	void ca02_2_conversas_conta_as_conversas_do_numero_mesmo_inativas_e_nao_as_dos_outros() {
		long b = semearNumero("b");
		long c = semearNumero("c");
		semearConversa(idDoPrincipal, JID_DO_BOT);
		semearConversa(b, JID_DO_BOT);
		semearConversa(b, OUTRO_JID);
		jdbc.sql("UPDATE conversa SET autorizada = FALSE WHERE numero_id = ?").param(b).update();
		var resposta = get("/api/numeros");
		assertThat(status(resposta)).as(texto(resposta)).isEqualTo(200);
		var lista = corpo(resposta);
		assertThat(lista.size()).isEqualTo(3);
		assertThat(lista.get(0).get("instancia").asString()).isEqualTo("teste");
		assertThat(lista.get(0).get("conversas").asLong()).isEqualTo(1);
		assertThat(lista.get(1).get("conversas").asLong()).isEqualTo(2);
		assertThat(lista.get(2).get("conversas").asLong()).isEqualTo(0);
		assertThat(c).isGreaterThan(b);
	}

	@Test
	void ca02_2_lista_vazia_e_um_array_vazio() {
		jdbc.sql("DELETE FROM numero").update();
		var r = get("/api/numeros");
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).strip()).isEqualTo("[]");
	}

	@Test
	void ca02_2_unicode_do_apelido_volta_inteiro_e_nenhum_segredo_aparece() {
		String apelido = "Atendimento 🛎️ ção ñ مرحبا";
		semearNumero("b", apelido, 0, 1, "desconhecido", null, null);
		var r = get("/api/numeros");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get(1).get("apelido").asString()).isEqualTo(apelido);
		for (String token : TOKEN_DO_WEBHOOK.values()) {
			assertThat(texto(r)).doesNotContain(token);
		}
		assertThat(texto(r)).doesNotContain(SEGREDO_DO_WEBHOOK).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(evo.pedidos()).as("listar não toca a Evolution").isEmpty();
	}
}
