package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CA15.20 (spec 15, D12, garantia 3): isolamento por numero. O mesmo cliente (jid) nos dois numeros, com mensagens, eventos, pedidos e
 * uso cruzados; nenhum filtro so por jid. Portes de test_spec14_indicadores.py::test_ca14_4_filtro_por_numero_nao_mistura e
 * test_ca14_4_sem_resposta_e_csv_filtram_o_numero.
 */
class IsolamentoDosIndicadoresTest extends BaseDosIndicadores {

	/** O mesmo cliente nos dois numeros, no mesmo periodo, com numeros diferentes de tudo (o _cruzado do Python). */
	private long[] cruzado() {
		long ca = conv(numA, J1, "2026-10-12T08:00:00");
		long u = msg(ca, "user", "2026-10-12T09:00:00", "pergunta no A");
		ped(ca, "2026-10-12T09:00:05").ultima(u).erro("http_500").acao(null).duracao(100).salvar();
		msg(ca, "assistant", "2026-10-12T09:00:30");
		long cb = conv(numB, J1, "2026-10-12T08:00:00");
		long cb2 = conv(numB, J2, "2026-10-12T08:00:00");
		for (long c : new long[] { cb, cb2 }) {
			long ub = msg(c, "user", "2026-10-12T15:00:00", "pergunta no B");
			msg(c, "user", "2026-10-12T15:00:05");
			ped(c, "2026-10-12T15:00:10").ultima(ub).acao("transferir").duracao(900).salvar();
			evento(c, "2026-10-12T15:00:20", "sistema", "{\"motivo\": \"erro_ia\"}");
			msg(c, "atendente", "2026-10-12T15:10:00");
		}
		long cb3 = conv(numB, J3, "2026-10-12T08:00:00");
		msg(cb3, "user", "2026-10-16T13:00:00", "sem resposta no B");
		ped(cb, "2026-10-12T16:00:00").sombra().avaliacao("boa").salvar();
		return new long[] { ca, cb, cb2, cb3 };
	}

	// port: test_spec14_indicadores.py::test_ca14_4_filtro_por_numero_nao_mistura
	@Test
	void ca15_20_indicadores_do_a_nao_contam_nada_do_b_e_vice_versa() {
		cruzado();
		var a = ind("2026-10-12", "2026-10-16", "numero_id", String.valueOf(numA));
		assertThat(a.path("volume").toString()).isEqualTo("{\"conversas_atendidas\":1,\"contatos_novos\":1,\"mensagens_recebidas\":1}");
		assertThat(a.path("tempos").path("primeira_resposta").toString()).isEqualTo(tempo(30.0, 30.0, 1));
		assertThat(a.path("transferencias").path("total").asInt()).isZero();
		assertThat(a.path("tempos").path("espera_transferencia").path("amostras").asInt()).isZero();
		int soma = 0;
		for (JsonNode l : a.path("mapa_hora")) {
			for (JsonNode v : l) {
				soma += v.asInt();
			}
		}
		assertThat(soma).isEqualTo(1);
		assertThat(a.path("mapa_hora").get(0).get(9).asInt()).isEqualTo(1);
		var porNumero = new ArrayList<Long>();
		a.path("por_numero").forEach(n -> porNumero.add(n.path("numero_id").asLong()));
		assertThat(porNumero).containsExactly(numA);
		var lista = new ArrayList<Long>();
		a.path("saude").path("numeros").path("lista").forEach(n -> lista.add(n.path("numero_id").asLong()));
		assertThat(lista).containsExactly(numA);
		assertThat(a.path("saude").path("pedidos").asInt()).isEqualTo(1);
		assertThat(a.path("saude").path("falhas").path("por_codigo").toString()).isEqualTo("{\"http_500\":1}");
		assertThat(a.path("saude").path("duracao_ms").path("mediana").asInt()).isEqualTo(100);
		assertThat(a.path("sombra").path("avaliadas").asInt()).as("a sombra do B nao entra no A").isZero();
		int conversasPorDia = 0;
		for (JsonNode d : a.path("por_dia")) {
			conversasPorDia += d.path("conversas").asInt();
		}
		assertThat(conversasPorDia).isEqualTo(1);
		assertThat(a.path("numeros").size()).as("numeros traz todos, mesmo com filtro").isGreaterThanOrEqualTo(2);

		var b = ind("2026-10-12", "2026-10-16", "numero_id", String.valueOf(numB));
		assertThat(b.path("volume").toString()).isEqualTo("{\"conversas_atendidas\":3,\"contatos_novos\":3,\"mensagens_recebidas\":5}");
		assertThat(b.path("transferencias").path("total").asInt()).isEqualTo(2);
		boolean achou = false;
		for (JsonNode m : b.path("transferencias").path("por_motivo")) {
			if (m.path("motivo").asString().equals("erro_ia")) {
				assertThat(m.path("total").asInt()).isEqualTo(2);
				achou = true;
			}
		}
		assertThat(achou).isTrue();
		assertThat(b.path("saude").path("falhas").path("total").asInt()).isZero();
		assertThat(b.path("saude").path("duracao_ms").path("mediana").asInt()).isEqualTo(900);
		assertThat(b.path("sombra").path("avaliadas").asInt()).isEqualTo(1);
		var porNumeroB = new ArrayList<Long>();
		b.path("por_numero").forEach(n -> porNumeroB.add(n.path("numero_id").asLong()));
		assertThat(porNumeroB).containsExactly(numB);
		assertThat(ind("2026-10-12", "2026-10-16").path("volume").path("conversas_atendidas").asInt()).isEqualTo(4);
	}

	// port: test_spec14_indicadores.py::test_ca14_4_sem_resposta_e_csv_filtram_o_numero
	@Test
	void ca15_20_sem_resposta_e_csv_com_filtro_so_trazem_o_a() {
		cruzado();
		long c = conv(numA, J4, "2026-10-01T08:00:00");
		msg(c, "user", "2026-10-16T13:00:00", "sem resposta no A");
		var sr = ok(SR, "numero_id", String.valueOf(numA));
		var numeros = new ArrayList<Long>();
		sr.path("conversas").forEach(i -> numeros.add(i.path("numero_id").asLong()));
		assertThat(numeros).containsOnly(numA).isNotEmpty();
		assertThat(sr.toString()).doesNotContain("no B");
		var todos = ok(SR);
		assertThat(todos.path("total").asInt()).isEqualTo(2);
		String corpo = csvTexto("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numA));
		var linhas = List.of(corpo.strip().split("\r\n"));
		assertThat(linhas).hasSize(2);
		assertThat(corpo).doesNotContain("Maria - Suporte");
		assertThat(linhas.get(1).split(";")[1]).isEqualTo("João - Vendas");
	}

	@Test
	void ca15_20_o_filtro_so_por_jid_nunca_acontece_o_mesmo_jid_nos_dois_numeros_fica_separado() {
		long ca = conv(numA, J1);
		long cb = conv(numB, J1);
		msg(ca, "user", "2026-10-16T12:00:00", "do A");
		msg(cb, "user", "2026-10-16T13:00:00", "do B");
		var a = ok(SR, "numero_id", String.valueOf(numA)).path("conversas");
		var b = ok(SR, "numero_id", String.valueOf(numB)).path("conversas");
		assertThat(a.size()).isEqualTo(1);
		assertThat(b.size()).isEqualTo(1);
		assertThat(a.get(0).path("ultima_mensagem").asString()).isEqualTo("do A");
		assertThat(b.get(0).path("ultima_mensagem").asString()).isEqualTo("do B");
		// a avaliacao so mexe no pedido pelo id, e nunca por jid
		long pa = ped(ca, "2026-10-16T12:30:00").sombra().salvar();
		long pb = ped(cb, "2026-10-16T12:30:00").sombra().salvar();
		assertThat(post("/sugestoes/" + pa + "/avaliacao", "{\"avaliacao\":\"boa\"}").status()).isEqualTo(200);
		assertThat(jdbc.sql("SELECT avaliacao FROM atendimento_pedido WHERE id = ?").param(pb).query(String.class).optional()).isEmpty();
	}
}
